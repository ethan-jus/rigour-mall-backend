package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.catalog.api.CheckoutCatalog;
import com.rigour.mall.catalog.api.checkout.CheckoutGiftRule;
import com.rigour.mall.catalog.api.checkout.CheckoutOffer;
import com.rigour.mall.catalog.api.checkout.CheckoutPromotionItem;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.dictionary.ProductUnitLabels;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.OrderSupplierLabel;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderSubmissionGift;
import com.rigour.mall.trade.api.OrderSubmissionItem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** 询价和成交复核使用同一份服务端计价逻辑。 */
@Component
public final class CheckoutCalculator {
    private static final BigDecimal FREE_SHIPPING = new BigDecimal("0.00");
    private final CheckoutCatalog catalog;

    private final OrderSupplyReads supply;
    private final ObjectMapper json;

    CheckoutCalculator(CheckoutCatalog catalog, OrderSupplyReads supply, ObjectMapper json) {
        this.supply = supply;
        this.json = json;
        this.catalog = catalog;
    }

    CheckoutPricing calculate(OrderIntention intent, String city, BigDecimal levelRate,
            BigDecimal baseRate, String choice, LocalDateTime now, boolean lock, ProductUnitLabels units) {
        var requested = intent.items();
        var offers = catalog.offers(requested.stream().map(PurchaseLine::offerId).toList(), lock)
                .stream().collect(Collectors.toMap(CheckoutOffer::offerId, Function.identity()));
        var lines = requested.stream().map(item -> price(item, offers.get(item.offerId()), lock)).toList();
        BigDecimal goods = lines.stream().map(OfferAmount::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (invalidGoodsAmount(goods)) {
            if (lock) throw TradeError.QUOTE_CHANGED.exception();
            throw TradeError.GOODS_AMOUNT_INVALID.field("items");
        }
        BigDecimal rate = intent.settlementMode() == OrderSettlementMode.CASH
                ? bestRate(levelRate, baseRate) : BigDecimal.ONE;
        BigDecimal payable = money(goods.multiply(rate));
        if (payable.signum() <= 0) {
            throw TradeError.PAYABLE_BELOW_CENT.exception();
        }
        var quantities = lines.stream().collect(Collectors.toMap(line -> line.offer().skuCode(), OfferAmount::baseQty));
        var rules = catalog.giftRules(requested.stream().map(PurchaseLine::skuCode).toList(), now, lock);
        // 同一订单只选一份，默认按目录返回的稳定优先级匹配。明示选择失效时不能静默换赠品。
        var picked = rules.stream().filter(rule -> choice == null || rule.ruleNo().equals(choice))
                .filter(rule -> eligible(rule, goods, quantities)).findFirst().orElse(null);
        if (choice != null && picked == null) {
            throw unavailable(lock, TradeError.GIFT_OPTION_INVALID);
        }
        // 实购和赠品都需要能完整冻结成交单位，禁止成交后从已变更的商品档案推算。
        if (picked != null && (picked.gift().baseUnit() == null || picked.gift().baseUnit().isBlank())) {
            throw unavailable(lock, TradeError.GIFT_BASE_UNIT_MISSING);
        }
        var options = rules.stream().map(rule -> option(rule, goods, quantities, picked, units)).toList();
        var warehouses = CheckoutWarehouses.resolve(supply, json, city, now, lock);
        // 实购和赠品一次批量取名。没有供应商的商品保留空快照，不依赖下单后的主档。
        var codes = new java.util.LinkedHashSet<String>();
        for (var line : lines) codes.add(line.offer().supplierCode());
        if (picked != null) codes.add(picked.gift().supplierCode());
        codes.removeIf(code -> code == null || code.isBlank());
        Map<String, String> suppliers = new java.util.HashMap<>();
        if (!codes.isEmpty()) {
            for (OrderSupplierLabel label : supply.supplierLabels(List.copyOf(codes))) {
                suppliers.put(label.supplierCode(), label.name());
            }
        }
        List<OrderSubmissionGift> gifts = picked == null ? List.of() : List.of(gift(picked, warehouses, suppliers));
        return new CheckoutPricing(allocate(lines, rate, warehouses, suppliers), gifts, goods, goods.subtract(payable), FREE_SHIPPING,
                payable, rate, options, picked, lines.stream().map(OfferAmount::offer).toList());
    }

    // 购物车与预结算共用销售单位换算、起订量和价格校验，避免加购后出现不同口径。
    static OfferAmount price(PurchaseLine line, CheckoutOffer offer, boolean lock) {
        if (offer == null) {
            throw unavailable(lock, TradeError.OFFER_UNAVAILABLE);
        }
        if (!line.skuCode().equals(offer.skuCode())) {
            throw unavailable(lock, TradeError.OFFER_SKU_MISMATCH);
        }
        if (offer.baseUnit() == null || offer.baseUnit().isBlank()) {
            throw unavailable(lock, TradeError.SKU_UNIT_MISSING);
        }
        if (offer.packQty() < 1 || offer.baseUnitPrice().signum() <= 0) {
            throw unavailable(lock, TradeError.PACK_OR_PRICE_INVALID);
        }
        long units = (long) line.quantity() * offer.packQty();
        long minimum = (long) offer.minSaleQty() * ("BOX".equals(offer.skuSaleUom()) ? offer.skuPackQty() : 1);
        if (units < minimum) {
            throw unavailable(lock, TradeError.BELOW_MINIMUM);
        }
        if (units > Integer.MAX_VALUE) {
            throw unavailable(lock, TradeError.UNIT_QUANTITY_OVERFLOW);
        }
        BigDecimal price = money(offer.baseUnitPrice().multiply(BigDecimal.valueOf(offer.packQty())));
        BigDecimal amount = price.multiply(BigDecimal.valueOf(line.quantity()));
        if (invalidGoodsAmount(amount)) {
            if (lock) throw TradeError.QUOTE_CHANGED.exception();
            throw TradeError.GOODS_AMOUNT_INVALID.field("items");
        }
        return new OfferAmount(offer, line.quantity(), (int) units, price, amount);
    }

    /** 行金额与订单合计均以两位小数落库，不能把超出 DECIMAL(18,2) 的金额当成可结算金额。 */
    static boolean invalidGoodsAmount(BigDecimal amount) {
        return amount.precision() > 18 || amount.signum() <= 0;
    }

    /** 公开商品和已勾选购物车都按本次总额判断。参考单价舍入为零时，多件合计仍可能满足结算条件。 */
    public static String cashEstimateWarning(BigDecimal goods, BigDecimal payable) {
        if (invalidGoodsAmount(goods)) return TradeError.GOODS_AMOUNT_INVALID.detail();
        return payable.signum() <= 0 ? TradeError.PAYABLE_BELOW_CENT.detail() : null;
    }

    /** 现金单仅在已启用的基础折扣和有效俱乐部等级折扣中择优。销售授权区间只用于主动改价。 */
    public static BigDecimal bestRate(BigDecimal levelRate, BigDecimal baseRate) {
        // 基础折扣关闭时由配置服务返回 1。匿名或无有效等级时只有基础折扣。
        if (!validRate(baseRate) || (levelRate != null && !validRate(levelRate))) {
            throw TradeError.CASH_DISCOUNT_INVALID.exception();
        }
        return (levelRate == null ? BigDecimal.ONE : levelRate).min(baseRate);
    }

    private static boolean validRate(BigDecimal rate) {
        return rate != null && rate.signum() > 0 && rate.compareTo(BigDecimal.ONE) <= 0;
    }

    // 按固定行序对累计应付取整到分，再取前后差，避免逐行舍入令整单差一分或末行负数。
    static List<OrderSubmissionItem> allocate(List<OfferAmount> lines, BigDecimal rate, CheckoutWarehouses warehouses,
                                               Map<String, String> suppliers) {
        var items = new ArrayList<OrderSubmissionItem>();
        var allocation = new LineAllocation(rate);
        for (var line : lines) {
            var offer = line.offer();
            BigDecimal due = allocation.add(line.amount());
            items.add(new OrderSubmissionItem(offer.listingId(), offer.productId(), offer.skuId(), offer.offerId(),
                    offer.productCode(), offer.skuCode(), offer.productName(), offer.skuSpec(),
                    offer.saleUnitMode().name(), line.quantity(), offer.packQty(), line.baseQty(),
                    line.price(), line.amount().subtract(due), due, offer.catalogVersion(), offer.coverFileKey(),
                    warehouses.code(offer.categoryCode(), offer.parentCategoryCode(), offer.rootCategoryCode()),
                    offer.baseUnit(), offer.categoryName(), suppliers.get(offer.supplierCode())));
        }
        return List.copyOf(items);
    }

    /** 每次计价单独创建，按在售编号升序累加有效实购行。购物车和报价共用同一分摊算法。 */
    static final class LineAllocation {
        private final BigDecimal rate;
        private BigDecimal goods = money(BigDecimal.ZERO);
        private BigDecimal payable = money(BigDecimal.ZERO);

        LineAllocation(BigDecimal rate) {
            this.rate = rate;
        }

        BigDecimal add(BigDecimal amount) {
            goods = goods.add(amount);
            var previous = payable;
            payable = discounted(goods);
            return payable.subtract(previous);
        }

        BigDecimal discounted(BigDecimal amount) {
            return money(amount.multiply(rate));
        }

        BigDecimal goods() {
            return goods;
        }

        BigDecimal payable() {
            return payable;
        }
    }

    private static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private static boolean eligible(CheckoutGiftRule rule, BigDecimal goods, Map<String, Integer> quantities) {
        return goods.compareTo(rule.minOrderAmount()) >= 0 && remaining(rule.condition(), quantities) == 0;
    }

    private static int remaining(CheckoutPromotionItem condition, Map<String, Integer> quantities) {
        if (condition == null) {
            return 0;
        }
        if (condition.packQty() <= 0) {
            throw TradeError.PROMOTION_PACK_INVALID.exception();
        }
        int bought = quantities.getOrDefault(condition.skuCode(), 0) / condition.packQty();
        return Math.max(condition.quantity() - bought, 0);
    }

    /** 目录与预结算共用买赠门槛和差额算法。 */
    public static PromotionChoice option(CheckoutGiftRule rule, BigDecimal goods, Map<String, Integer> quantities,
            CheckoutGiftRule picked, ProductUnitLabels units) {
        var gift = rule.gift();
        var condition = rule.condition();
        return new PromotionChoice(rule.ruleNo(), rule.ruleName(), eligible(rule, goods, quantities), rule == picked,
                new QuotedGift(gift.skuCode(), gift.productName(), gift.quantity(), unit(gift, units),
                        gift.skuSpec(), gift.packQty(), units.base(gift.baseUnit())),
                rule.minOrderAmount().signum() == 0 ? null : rule.minOrderAmount().subtract(goods)
                        .max(BigDecimal.ZERO).setScale(2, RoundingMode.CEILING),
                condition == null ? null : remaining(condition, quantities), condition == null ? null : unit(condition, units),
                rule.minOrderAmount(), condition == null ? null : condition.skuCode(),
                condition == null ? null : condition.productName(), condition == null ? null : condition.quantity(),
                condition == null ? null : quantities.getOrDefault(condition.skuCode(), 0) / condition.packQty(),
                condition == null ? null : condition.packQty());
    }

    private static String unit(CheckoutPromotionItem item, ProductUnitLabels units) {
        return unitName(item.unitMode(), item.baseUnit(), units);
    }

    /** 实购和赠品在预结算、合同正文中共用同一套主辅计量单位。 */
    static String unitName(SaleUnitMode mode, String baseUnit, ProductUnitLabels units) {
        return mode == SaleUnitMode.CASE ? units.box() : units.base(baseUnit);
    }

    private static OrderSubmissionGift gift(CheckoutGiftRule rule, CheckoutWarehouses warehouses,
                                             Map<String, String> suppliers) {
        var item = rule.gift();
        long units = (long) item.quantity() * item.packQty();
        if (units <= 0 || units > Integer.MAX_VALUE) {
            throw TradeError.GIFT_QUANTITY_INVALID.exception();
        }
        return new OrderSubmissionGift(rule.ruleId(), item.skuId(), rule.ruleNo(), item.skuCode(),
                item.productName(), (int) units,
                warehouses.code(item.categoryCode(), item.parentCategoryCode(), item.rootCategoryCode()),
                item.productCode(), item.skuSpec(), item.unitMode().name(), item.quantity(), item.packQty(),
                item.baseUnit(), item.categoryName(), suppliers.get(item.supplierCode()),
                FrozenGiftRules.snapshot(rule));
    }

    private static BizException unavailable(boolean lock, TradeError reason) {
        if (!lock) return reason.exception();
        // 原因模板自带操作指引。提交旧报价时只保留原因，由报价异常给出统一的下一步。
        String detail = reason.detail();
        int action = detail.indexOf("，请");
        String cause = action < 0 ? detail : detail.substring(0, action);
        return TradeError.QUOTED_OFFER_CHANGED.exception(TradeError.QUOTED_OFFER_CHANGED.detail().formatted(cause));
    }
}
