package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.catalog.api.CheckoutCatalog;
import com.rigour.mall.catalog.api.checkout.CheckoutOffer;
import com.rigour.mall.catalog.api.dto.Image;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.trade.api.CartLine;
import com.rigour.mall.trade.api.TradeCart;
import com.rigour.mall.usecase.dictionary.ProductUnitLabels;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.trade.checkout.CartView.CartItem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 买家采购单。与提交订单按同一会员行串行写入，同一俱乐部的不同买家独立管理。 */
@Service
public class MiniCart {
    private static final DefaultRedisScript<Long> RELEASE_ADD = new DefaultRedisScript<>("""
            if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('del',KEYS[1]) end
            return 0
            """, Long.class);
    private final CheckoutBuyerReads buyers;
    private final MiniCheckoutSubjects subjects;
    private final TradeCart cart;
    private final CheckoutCatalog catalog;
    private final SystemDictionaries dictionaries;
    private final CosObjectStorage images;
    private final IdGenerator ids;
    private final StringRedisTemplate redis;

    MiniCart(CheckoutBuyerReads buyers, MiniCheckoutSubjects subjects, TradeCart cart, CheckoutCatalog catalog,
             SystemDictionaries dictionaries, CosObjectStorage images, IdGenerator ids, StringRedisTemplate redis) {
        this.buyers = buyers;
        this.subjects = subjects;
        this.cart = cart;
        this.catalog = catalog;
        this.dictionaries = dictionaries;
        this.images = images;
        this.ids = ids;
        this.redis = redis;
    }

    /**
     * 仅接受绝对数量和勾选状态，不接收主体或价格。
     * @param itemId 采购单明细 ID
     * @param version 原始行版本
     * @param quantity 修改后销售单位数，空值保持不变
     * @param selected 修改后勾选状态，空值保持不变
     */
    public record Edit(long itemId, long version, Integer quantity, Boolean selected) {}

    /** 由会员和可采购俱乐部决定范围。个人采购的俱乐部编码为空串。 */
    private record Scope(String userNo, String clubCode, String clubId, BigDecimal levelRate) {}

    @Transactional(readOnly = true)
    public CartView get(long buyerId, Long clubId) {
        return view(scope(buyerId, clubId, false));
    }

    /** 以在售编号回查真实规格，重复加购累加并勾选，按合计数量核对起订量。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CartView add(long buyerId, Long clubId, PurchaseLine request, String key) {
        if (key == null || !key.matches("[!-~]{1,128}") || key.contains(",")) {
            throw BizException.badRequest("Idempotency-Key", "加购请求号无效，请刷新后重试");
        }
        var scope = scope(buyerId, clubId, true);
        var current = cart.items(scope.userNo(), scope.clubCode(), true).stream()
                .filter(row -> row.skuCode().equals(request.skuCode())).findFirst().orElse(null);
        var offer = offers(List.of(request.offerId()), true).get(request.offerId());
        if (current != null && !current.offerId().equals(request.offerId())) {
            throw BizException.stateConflict("该规格在售编号已变化，请移除旧商品后重新加购");
        }
        int count = current == null ? 0 : quantity(current, offer);
        int units = baseQuantity(request.offerId(), request.skuCode(), (long) count + request.quantity(), offer, "quantity");
        // 只保存短期请求摘要，不将采购单或价格缓存。先做业务校验，避免无效输入占用重试键。
        var dedup = "rigour:mall:trade:cart:add:" + buyerId + ":" + QuoteTickets.hash(key);
        var owner = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(dedup, owner, Duration.ofMinutes(10)))) {
            throw BizException.duplicate("本次加购请求已处理，请刷新采购单");
        }
        // 仅明确回滚时释放本次占位。连接中断导致提交结果未知时仍需防重，旧事务也不能误删后来的键。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) redis.execute(RELEASE_ADD, List.of(dedup), owner);
            }
        });
        if (current == null) {
            var line = new CartLine(ids.nextId(), request.offerId(), request.skuCode(), units, true, 1);
            checkCount(cart.insert(scope.userNo(), scope.clubCode(), line), 1);
        } else {
            var line = new CartLine(current.id(), current.offerId(), current.skuCode(), units, true, current.version());
            checkCount(cart.update(scope.userNo(), scope.clubCode(), List.of(line)), 1);
        }
        return view(scope);
    }

    /** 先校验全部明细，再一次更新，任一行越权、版本冲突或数量无效则整体回滚。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CartView change(long buyerId, Long clubId, List<Edit> edits) {
        if (edits.stream().map(Edit::itemId).distinct().count() != edits.size()) {
            throw BizException.badRequest("items", "同一采购单明细不可重复提交");
        }
        var scope = scope(buyerId, clubId, true);
        var rows = cart.items(scope.userNo(), scope.clubCode(), true).stream()
                .collect(Collectors.toMap(CartLine::id, Function.identity()));
        var requested = edits.stream().map(edit -> checked(rows.get(edit.itemId()), edit.version())).toList();
        var offers = offers(requested.stream().map(CartLine::offerId).toList(), true);
        var updates = new ArrayList<CartLine>();
        for (int i = 0; i < edits.size(); i++) {
            var edit = edits.get(i);
            var row = requested.get(i);
            if (edit.quantity() == null && edit.selected() == null) {
                throw BizException.badRequest("items[" + i + "]", "第 " + (i + 1) + " 条采购单明细请指定购买数量或勾选状态");
            }
            int units = row.baseQuantity();
            // 失效行仍允许取消勾选及移除，不能在停售后继续追加购买。
            if (edit.quantity() != null || Boolean.TRUE.equals(edit.selected())) {
                var offer = offers.get(row.offerId());
                int count = edit.quantity() != null ? edit.quantity() : quantity(row, offer);
                units = baseQuantity(row.offerId(), row.skuCode(), count, offer, "items[" + i + "].quantity");
            }
            boolean selected = edit.selected() == null ? row.selected() : edit.selected();
            updates.add(new CartLine(row.id(), row.offerId(), row.skuCode(), units, selected, row.version()));
        }
        checkCount(cart.update(scope.userNo(), scope.clubCode(), updates), updates.size());
        return view(scope);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void remove(long buyerId, Long clubId, long itemId, long version) {
        var scope = scope(buyerId, clubId, true);
        var row = cart.items(scope.userNo(), scope.clubCode(), true).stream()
                .filter(line -> line.id() == itemId).findFirst().orElse(null);
        checked(row, version);
        checkCount(cart.remove(scope.userNo(), scope.clubCode(), itemId, version), 1);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int clear(long buyerId, Long clubId) {
        var scope = scope(buyerId, clubId, true);
        return cart.clear(scope.userNo(), scope.clubCode());
    }

    private Scope scope(long buyerId, Long clubId, boolean lock) {
        var buyer = lock ? buyers.lockActiveBuyer(buyerId) : buyers.findActiveBuyer(buyerId);
        var club = subjects.select(buyer, clubId, lock);
        if (buyer.userNo() == null || buyer.userNo().isBlank()
                || club != null && (club.clubCode() == null || club.clubCode().isBlank())) {
            throw BizException.stateConflict("会员或俱乐部资料不完整，请联系管理员补全编号");
        }
        return club == null ? new Scope(buyer.userNo(), "", null, null)
                : new Scope(buyer.userNo(), club.clubCode(), Long.toString(club.clubId()), club.levelDiscountRate());
    }

    private Map<String, CheckoutOffer> offers(List<String> offerIds, boolean lock) {
        return catalog.offers(offerIds, lock).stream().collect(Collectors.toMap(CheckoutOffer::offerId, Function.identity()));
    }

    private static CartLine checked(CartLine row, long version) {
        if (row == null) {
            throw BizException.notFound("未找到当前采购单明细，请刷新采购单后重试");
        }
        checkCount(row.version(), version);
        return row;
    }

    private static void checkCount(long actual, long expected) {
        if (actual != expected) {
            throw BizException.versionConflict("采购单已变化，请刷新后重试");
        }
    }

    private static int quantity(CartLine row, CheckoutOffer offer) {
        if (offer == null || !row.skuCode().equals(offer.skuCode())) {
            throw BizException.stateConflict("商品已停售或规格已变化，请重新选择商品");
        }
        if (offer.packQty() <= 0 || row.baseQuantity() % offer.packQty() != 0) {
            throw BizException.stateConflict("箱规已变化，请重新选择购买数量");
        }
        return row.baseQuantity() / offer.packQty();
    }

    private static int baseQuantity(String offerId, String skuCode, long quantity, CheckoutOffer offer, String field) {
        if (quantity < 1 || quantity > 1_000_000) {
            throw BizException.badRequest(field, "同一规格的购买总数须在 1 至 1000000 之间，请调整购买数量");
        }
        return CheckoutCalculator.price(new PurchaseLine(offerId, skuCode, (int) quantity), offer, false).baseQty();
    }

    private CartView view(Scope scope) {
        var rows = cart.items(scope.userNo(), scope.clubCode(), false);
        var offers = offers(rows.stream().map(CartLine::offerId).toList(), false);
        var units = offers.isEmpty() ? ProductUnitLabels.CODES : dictionaries.productUnits();
        var items = new ArrayList<CartItem>();
        var quantities = new LinkedHashMap<String, Integer>();
        long total = 0;
        long selected = 0;
        var goods = BigDecimal.ZERO.setScale(2);
        for (var row : rows) {
            var item = item(row, offers.get(row.offerId()), units);
            items.add(item);
            if (item.available()) {
                total += item.quantity();
                if (item.selected()) {
                    selected += item.quantity();
                    goods = goods.add(item.lineAmount());
                    quantities.put(item.skuCode(), item.baseUnitQuantity());
                }
            }
        }
        // 未绑定收货地址，仅估算全国现金折扣及等级优惠。下单以预结算重新核价为准。
        var now = LocalDateTime.now(ZoneOffset.UTC);
        var rate = selected == 0 ? BigDecimal.ONE : CheckoutCalculator.bestRate(goods, scope.levelRate(),
                subjects.policy(false).cashRate(), catalog.cashDiscountRules(null, null, now, false));
        var payable = goods.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        var options = new ArrayList<PromotionChoice>();
        if (!quantities.isEmpty()) {
            for (var rule : catalog.giftRules(List.copyOf(quantities.keySet()), now, false)) {
                options.add(CheckoutCalculator.option(rule, goods, quantities, null, units));
            }
        }
        return new CartView(scope.clubId(), items, total, selected, goods, goods.subtract(payable), payable, rate, options);
    }

    private CartItem item(CartLine row, CheckoutOffer offer, ProductUnitLabels units) {
        Integer count = null;
        OfferAmount amount = null;
        String reason = null;
        try {
            count = quantity(row, offer);
            if (count < 1 || count > 1_000_000) {
                throw BizException.stateConflict("购买数量超出可结算范围，请调整数量后重试");
            }
            amount = CheckoutCalculator.price(new PurchaseLine(row.offerId(), row.skuCode(), count), offer, false);
        } catch (BizException invalid) {
            reason = invalid.getMessage();
        }
        boolean matched = offer != null && row.skuCode().equals(offer.skuCode());
        String key = matched ? offer.coverFileKey() : null;
        var image = key == null ? null : new Image(key, images.publicImageUrl(key).orElse(null), 0);
        String unit = !matched ? null : offer.saleUnitMode() == SaleUnitMode.CASE ? units.box() : units.base(offer.baseUnit());
        Long minimum = !matched || offer.packQty() < 1 ? null : Math.ceilDiv(
                (long) offer.minSaleQty() * ("BOX".equals(offer.skuSaleUom()) ? offer.skuPackQty() : 1), offer.packQty());
        return new CartItem(Long.toString(row.id()), Long.toString(row.version()), row.selected(), amount != null,
                reason, row.offerId(), row.skuCode(), matched ? offer.productName() : null, matched ? offer.skuSpec() : null,
                matched ? offer.categoryName() : null, image, unit, count, matched ? offer.packQty() : null, minimum, row.baseQuantity(),
                amount == null ? null : amount.price(), amount == null ? null : amount.amount());
    }
}
