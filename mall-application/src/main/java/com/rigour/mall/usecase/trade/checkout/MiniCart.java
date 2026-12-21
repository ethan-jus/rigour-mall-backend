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
import com.rigour.mall.trade.api.TradeError;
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

/** 买家购物车。与提交订单按同一会员行串行写入，同一俱乐部的不同买家独立管理。 */
@Service
public class MiniCart {
    private static final Duration ADD_TTL = Duration.ofMinutes(10);
    private static final DefaultRedisScript<Long> RENEW_ADD = new DefaultRedisScript<>("""
            if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('pexpire',KEYS[1],ARGV[2]) end
            return 0
            """, Long.class);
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
     * @param itemId 购物车明细 ID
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
            throw TradeError.CART_REQUEST_KEY_INVALID.field("Idempotency-Key");
        }
        if (request.quantity() < 1 || request.quantity() > 1_000_000) {
            throw TradeError.CART_ADD_QUANTITY_INVALID.field("quantity");
        }
        var scope = scope(buyerId, clubId, true);
        reserveAdd(buyerId, key);
        var current = cart.lockSku(scope.userNo(), scope.clubCode(), request.skuCode());
        var offer = offers(List.of(request.offerId()), true).get(request.offerId());
        if (current != null && !current.offerId().equals(request.offerId())) {
            throw TradeError.CART_OFFER_CHANGED.exception();
        }
        int count = current == null ? 0 : quantity(current, offer);
        int units = baseQuantity(request.offerId(), request.skuCode(), (long) count + request.quantity(), offer, "quantity");
        if (current == null) {
            var line = new CartLine(ids.nextId(), request.offerId(), request.skuCode(), units, true, 1);
            checkCount(cart.insert(scope.userNo(), scope.clubCode(), line), 1);
        } else {
            var line = new CartLine(current.id(), current.offerId(), current.skuCode(), units, true, current.version());
            checkCount(cart.update(scope.userNo(), scope.clubCode(), List.of(line)), 1);
        }
        return view(scope);
    }

    /** 同一会员串行加购。回滚仅释放自己的键，提交结果未知时保留占位供客户端刷新确认。 */
    private void reserveAdd(long buyerId, String key) {
        var dedup = "rigour:mall:trade:cart:add:" + buyerId + ":" + QuoteTickets.hash(key);
        var owner = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(dedup, owner, ADD_TTL))) {
            throw TradeError.CART_ADD_REPLAY.exception();
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void beforeCommit(boolean readOnly) {
                // 防重键先于事务过期、丢失或被替换时，不允许在无保护的状态下提交累计数量。
                var renewed = redis.execute(RENEW_ADD, List.of(dedup), owner, Long.toString(ADD_TTL.toMillis()));
                if (!Long.valueOf(1).equals(renewed)) {
                    throw TradeError.CART_ADD_EXPIRED.exception();
                }
            }

            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) redis.execute(RELEASE_ADD, List.of(dedup), owner);
            }
        });
    }

    /** 先校验全部明细，再一次更新，任一行越权、版本冲突或数量无效则整体回滚。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CartView change(long buyerId, Long clubId, List<Edit> edits) {
        if (edits.isEmpty() || edits.size() > 100) {
            throw TradeError.CART_BATCH_SIZE_INVALID.field("items");
        }
        var itemIds = edits.stream().map(Edit::itemId).toList();
        if (itemIds.stream().distinct().count() != edits.size()) {
            throw TradeError.CART_LINE_DUPLICATE.field("items");
        }
        var scope = scope(buyerId, clubId, true);
        var rows = cart.lockItems(scope.userNo(), scope.clubCode(), itemIds).stream()
                .collect(Collectors.toMap(CartLine::id, Function.identity()));
        var requested = edits.stream().map(edit -> checked(rows.get(edit.itemId()), edit.version())).toList();
        var offers = offers(requested.stream().map(CartLine::offerId).toList(), true);
        var updates = new ArrayList<CartLine>();
        for (int i = 0; i < edits.size(); i++) {
            var edit = edits.get(i);
            var row = requested.get(i);
            if (edit.quantity() == null && edit.selected() == null) {
                throw TradeError.CART_EDIT_REQUIRED.field("items[" + i + "]",
                    TradeError.CART_EDIT_REQUIRED.detail().formatted(i + 1));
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
        var row = cart.lockItems(scope.userNo(), scope.clubCode(), List.of(itemId)).stream().findFirst().orElse(null);
        checked(row, version);
        checkCount(cart.remove(scope.userNo(), scope.clubCode(), itemId, version), 1);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int clear(long buyerId, Long clubId, String cartRevision) {
        if (cartRevision != null && !cartRevision.matches("[0-9a-f]{64}")) {
            throw TradeError.CART_REVISION_INVALID.field("cartRevision");
        }
        var scope = scope(buyerId, clubId, true);
        if (cartRevision == null) return cart.clear(scope.userNo(), scope.clubCode());
        var rows = cart.items(scope.userNo(), scope.clubCode(), true);
        if (!cartRevision.equals(revision(scope, rows))) {
            throw TradeError.CART_CLEAR_STALE.exception();
        }
        int removed = cart.clear(scope.userNo(), scope.clubCode());
        checkCount(removed, rows.size());
        return removed;
    }

    /** 只标识当前采购意向，价格变化不改变版本。锁定读取与页面读取均按明细 ID 降序。 */
    private static String revision(Scope scope, List<CartLine> rows) {
        var data = new StringBuilder();
        appendCode(data, scope.userNo());
        appendCode(data, scope.clubCode());
        data.append(scope.clubId()).append('|');
        for (var row : rows) {
            appendCode(data, row.offerId());
            appendCode(data, row.skuCode());
            data.append(row.id()).append('|').append(row.version()).append('|')
                    .append(row.baseQuantity()).append('|').append(row.selected()).append('|');
        }
        return QuoteTickets.hash(data.toString());
    }

    private static void appendCode(StringBuilder data, String value) {
        data.append(value.length()).append(':').append(value);
    }

    private Scope scope(long buyerId, Long clubId, boolean lock) {
        var buyer = lock ? buyers.lockActiveBuyer(buyerId) : buyers.findActiveBuyer(buyerId);
        var club = subjects.select(buyer, clubId, lock);
        if (buyer.userNo() == null || buyer.userNo().isBlank()
                || club != null && (club.clubCode() == null || club.clubCode().isBlank())) {
            throw TradeError.BUYER_REFERENCE_MISSING.exception();
        }
        return club == null ? new Scope(buyer.userNo(), "", null, null)
                : new Scope(buyer.userNo(), club.clubCode(), Long.toString(club.clubId()), club.levelDiscountRate());
    }

    private Map<String, CheckoutOffer> offers(List<String> offerIds, boolean lock) {
        return catalog.offers(offerIds, lock).stream().collect(Collectors.toMap(CheckoutOffer::offerId, Function.identity()));
    }

    private static CartLine checked(CartLine row, long version) {
        if (row == null) {
            throw TradeError.CART_ITEM_NOT_FOUND.exception();
        }
        checkCount(row.version(), version);
        return row;
    }

    private static void checkCount(long actual, long expected) {
        if (actual != expected) {
            throw TradeError.CART_VERSION_CHANGED.exception();
        }
    }

    private static int quantity(CartLine row, CheckoutOffer offer) {
        if (offer == null || !row.skuCode().equals(offer.skuCode())) {
            throw TradeError.CART_SKU_UNAVAILABLE.exception();
        }
        if (offer.packQty() <= 0 || row.baseQuantity() % offer.packQty() != 0) {
            throw TradeError.CART_PACK_CHANGED.exception();
        }
        return row.baseQuantity() / offer.packQty();
    }

    private static int baseQuantity(String offerId, String skuCode, long quantity, CheckoutOffer offer, String field) {
        if (quantity < 1 || quantity > 1_000_000) {
            throw TradeError.CART_QUANTITY_INVALID.field(field);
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
        // 购物车仅按基础折扣和本次采购主体的等级估价。下单以预结算重新核价为准。
        var now = LocalDateTime.now(ZoneOffset.UTC);
        var rate = selected == 0 ? BigDecimal.ONE : CheckoutCalculator.bestRate(scope.levelRate(),
                subjects.policy(false).cashRate());
        var payable = goods.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        var options = new ArrayList<PromotionChoice>();
        if (!quantities.isEmpty()) {
            for (var rule : catalog.cartGiftRules(now)) {
                options.add(CheckoutCalculator.option(rule, goods, quantities, null, units));
            }
        }
        return new CartView(scope.clubId(), revision(scope, rows), items, total, selected, goods, goods.subtract(payable),
                payable, rate, options);
    }

    private CartItem item(CartLine row, CheckoutOffer offer, ProductUnitLabels units) {
        Integer count = null;
        OfferAmount amount = null;
        String reason = null;
        try {
            count = quantity(row, offer);
            if (count < 1 || count > 1_000_000) {
                throw TradeError.CART_QUANTITY_UNSETTLEABLE.exception();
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
