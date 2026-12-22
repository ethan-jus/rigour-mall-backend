package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.SaleError;
import com.rigour.mall.catalog.api.CheckoutCatalog;
import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.checkout.CheckoutGiftRule;
import com.rigour.mall.catalog.api.dto.MiniGiftProgress;
import com.rigour.mall.catalog.api.dto.MiniProductDetail;
import com.rigour.mall.catalog.api.dto.MiniPurchase;
import com.rigour.mall.catalog.api.dto.Offer;
import com.rigour.mall.catalog.api.dto.Product;
import com.rigour.mall.catalog.api.dto.ProductSearch;
import com.rigour.mall.catalog.api.enums.CatalogSort;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.usecase.dictionary.ProductUnitLabels;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.trade.checkout.CheckoutCalculator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 每次读取同一事务快照，商品、库存、公开估价与单位均按页批量取数。 */
@Service
public class MiniCatalogQueries {
    private static final Logger LOG = LoggerFactory.getLogger(MiniCatalogQueries.class);

    private final ListingCatalog listings;
    private final ListingImageLinks links;
    private final CheckoutCatalog rules;
    private final MiniListingMapper mapper;
    private final OrderSupplyReads supply;
    private final SystemDictionaries dictionaries;
    private final PaymentTerms payment;
    private final ObjectMapper json;

    MiniCatalogQueries(ListingCatalog listings, ListingImageLinks links, CheckoutCatalog rules,
                       MiniListingMapper mapper, OrderSupplyReads supply, SystemDictionaries dictionaries,
                       PaymentTerms payment, ObjectMapper json) {
        this.payment = payment;
        this.listings = listings;
        this.links = links;
        this.rules = rules;
        this.mapper = mapper;
        this.supply = supply;
        this.dictionaries = dictionaries;
        this.json = json;
    }

    /** 热门排序先汇总筛选范围的库存，再按页取图文。其他排序只汇总本页货架的库存。 */
    @Transactional(readOnly = true)
    public PageResponse<Product> products(ProductSearch request, String provinceCode, String cityCode) {
        PageResponse.validate(request.page(), request.size());
        var search = new ProductSearch(clean(request.categoryCode()), clean(request.keyword()),
                request.sort(), request.page(), request.size());
        validateRegion(provinceCode, cityCode);
        boolean hot = search.sort() == CatalogSort.HOT;
        List<MiniListingStock> ranked = hot
                ? mapper.stock(search, (search.page() - 1L) * search.size(), List.of()) : List.of();
        var page = listings.publishedProducts(search, ranked.stream().map(MiniListingStock::saleProductNo).toList());
        if (page.items().isEmpty()) {
            return page;
        }
        var rows = hot ? ranked : mapper.stock(null, 0, page.items().stream().map(Product::saleProductNo).toList());
        var stock = rows.stream().collect(Collectors.toMap(MiniListingStock::saleProductNo, Function.identity()));
        var now = LocalDateTime.now(ZoneOffset.UTC);
        var baseRate = payment.checkoutPolicy(false).cashRate();
        var direct = directCategories(now);
        var units = dictionaries.productUnits();
        var items = page.items().stream().map(product -> links.attach(product, units,
                estimate(product.defaultOffer(), stock.get(product.saleProductNo()), null,
                        units, baseRate, direct, List.of()))).toList();
        LOG.info("小程序选品估价 traceId={} 排序={} 省码={} 市码={} 页码={} 本页数量={}",
                MDC.get("catalogTraceId"), search.sort(), provinceCode, cityCode, page.page(), items.size());
        return PageResponse.of(items, page.total(), page.page(), page.size());
    }

    /** 当前在售编号一一对应正式规格。使用目录返回的当前编号兼容历史编号查询。 */
    @Transactional(readOnly = true)
    public MiniProductDetail product(String saleProductNo, Integer quantity, String provinceCode, String cityCode) {
        if (quantity != null && (quantity <= 0 || quantity > 1_000_000)) {
            throw SaleError.MINI_QUANTITY_INVALID.field("quantity");
        }
        validateRegion(provinceCode, cityCode);
        var product = listings.publishedProduct(saleProductNo);
        var offer = product.offers().getFirst();
        var rows = mapper.stock(null, 0, List.of(product.saleProductNo()));
        var now = LocalDateTime.now(ZoneOffset.UTC);
        var units = dictionaries.productUnits();
        var result = estimate(offer, rows.isEmpty() ? null : rows.getFirst(), quantity, units,
                payment.checkoutPolicy(false).cashRate(), directCategories(now),
                rules.giftRules(List.of(offer.skuCode()), now, false));
        LOG.info("小程序详情估价 traceId={} 在售编号={} 省码={} 市码={} 数量={} 折前={} 现金参考价={} 赠品规则数={}",
                MDC.get("catalogTraceId"), product.saleProductNo(), provinceCode, cityCode, result.quantity(),
                result.originalAmount(), result.cashAmount(), result.promotions().size());
        return links.attach(product, units, result);
    }

    private void validateRegion(String province, String city) {
        if (province == null && city == null) {
            return;
        }
        if (province == null || !province.matches("[0-9]{6}")) {
            throw SaleError.MINI_PROVINCE_INVALID.field("provinceCode");
        }
        if (city != null && !city.matches("[0-9]{6}")) {
            throw SaleError.MINI_CITY_INVALID.field("cityCode");
        }
        if (!mapper.validRegion(province, city)) {
            throw city == null
                    ? SaleError.MINI_PROVINCE_UNAVAILABLE.field("provinceCode")
                    : SaleError.MINI_REGION_UNAVAILABLE.field("cityCode");
        }
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    // 目录只标记必须总部直发的品类，不能据定位或全仓库存承诺具体发货仓。下单按收货地址再次选仓。
    private Set<String> directCategories(LocalDateTime now) {
        // 直发提示是可选信息。策略读取或解析失败不影响估价，未知不能等同于非直发。
        JsonNode codes;
        try {
            String policy = supply.headquartersCategories(now, false);
            if (policy == null) {
                return null;
            }
            codes = json.readTree(policy);
        } catch (RuntimeException ex) {
            LOG.warn("小程序商品直发策略不可用，暂不展示直发标志 traceId={} 异常类型={}",
                    MDC.get("catalogTraceId"), ex.getClass().getSimpleName());
            return null;
        }
        if (codes == null || !codes.isArray()) {
            return null;
        }
        var direct = new HashSet<String>();
        for (var code : codes) {
            if (!code.isString() || code.asString().isBlank()) {
                return null;
            }
            direct.add(code.asString().trim());
        }
        return direct;
    }

    static MiniPurchase estimate(Offer offer, MiniListingStock stock, Integer requested, ProductUnitLabels units,
                                 BigDecimal baseRate, Set<String> direct, List<CheckoutGiftRule> gifts) {
        if (stock == null) {
            throw SaleError.MINI_PRODUCT_UNAVAILABLE.exception();
        }
        long minimum = Math.ceilDiv(stock.minimumPieces(), (long) offer.packQty());
        long quantity = requested == null ? minimum : requested;
        String unit = offer.saleUnitMode() == SaleUnitMode.CASE ? units.box() : units.base(offer.baseUnit());
        if (quantity < minimum) {
            var reason = SaleError.MINI_MINIMUM_REQUIRED;
            throw reason.field("quantity", reason.detail().formatted(minimum, unit == null ? "" : unit));
        }
        if (quantity > 1_000_000 || quantity * offer.packQty() > Integer.MAX_VALUE) {
            throw SaleError.MINI_QUANTITY_OVERFLOW.field("quantity");
        }
        var price = money(offer.listPrice());
        var original = price.multiply(BigDecimal.valueOf(quantity));
        if (original.precision() > 18) {
            throw SaleError.MINI_AMOUNT_OVERFLOW.field("quantity");
        }
        // 匿名目录只展示基础现金折扣。买赠资格按折前金额计算。
        var rate = CheckoutCalculator.bestRate(null, baseRate);
        var cash = money(original.multiply(rate));
        var quantities = Map.of(offer.skuCode(), (int) (quantity * offer.packQty()));
        var progress = gifts.stream().map(rule -> {
            var option = CheckoutCalculator.option(rule, original, quantities, null, units);
            var gift = option.gift();
            return new MiniGiftProgress(option.selectionId(), option.ruleName(), option.eligible(),
                    gift.skuCode(), gift.productName(), gift.quantity(), gift.unitName(), option.remainingAmount(),
                    option.remainingQty(), option.unitName(), option.minOrderAmount(), option.conditionSkuCode(),
                    option.conditionName(), option.requiredQty(), option.purchasedQty(), option.conditionPackQty());
        }).toList();
        boolean hq = direct != null && (direct.contains(stock.categoryCode())
                || (stock.parentCategoryCode() != null && direct.contains(stock.parentCategoryCode()))
                || (stock.rootCategoryCode() != null && direct.contains(stock.rootCategoryCode())));
        return new MiniPurchase(stock.stockQuantity(), stock.stockWarning(), direct == null ? null : hq,
                unit, stock.casePackQty(), (int) minimum, (int) quantity, rate, money(price.multiply(rate)),
                original, cash, original.subtract(cash), progress, CheckoutCalculator.cashEstimateWarning(original, cash));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
