package com.rigour.mall.usecase.trade;

import com.rigour.mall.finance.api.ledger.OrderReceivables;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPriceBaseLine;
import com.rigour.mall.trade.api.OrderPriceChangeLine;
import com.rigour.mall.trade.api.OrderSalesAdjustment;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.trade.view.OrderAdjustmentResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 对后台销售设置及软删执行授权、幂等和并发保护。 */
@Service
public class ManageOrderOperations {
    private static final Pattern ORDER_NUMBER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,31}");

    private final TradeOrderReads reads;
    private final TradeOrderAdministration trade;
    private final OrderReceivables receivables;
    private final OrderOperatingPolicy policy;
    private final AdminOrderIdempotency idempotency;

    ManageOrderOperations(TradeOrderReads reads, TradeOrderAdministration trade, OrderOperatingPolicy policy,
                          AdminOrderIdempotency idempotency, OrderReceivables receivables) {
        this.receivables = receivables;
        this.reads = reads;
        this.trade = trade;
        this.policy = policy;
        this.idempotency = idempotency;
    }

    /** 在同一事务计算、保留新报价，并更新订单当前金额及成交明细。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderAdjustmentResult adjust(Actor actor, String orderNo, OrderAdjustmentCommand command, String key) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.ADJUST);
        requireOrderNumber(orderNo);
        return idempotency.run(actor.access().id(), "ORDER_ADJUST", key, List.of(orderNo, command),
                OrderAdjustmentResult.class, () -> change(actor, orderNo, command));
    }

    /** 只允许删除无下游事实的未成交现金订单。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Actor actor, String orderNo, long version, String key) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.DELETE);
        requireOrderNumber(orderNo);
        if (version <= 0) {
            throw TradeError.ORDER_VERSION_INVALID.field("version");
        }
        idempotency.run(actor.access().id(), "ORDER_DELETE", key, List.of(orderNo, version),
                Boolean.class, () -> {
                    var order = lock(orderNo, version);
                    boolean related = policy.review(actor, Map.of(order.id(), order.orderNo())).blocksDeletion(order.id());
                    if (!policy.mayDelete(actor, order, related)) {
                        throw TradeError.ORDER_DELETE_NOT_ALLOWED.exception();
                    }
                    receivables.close(orderNo, order.clubCode(), order.payableAmount(), actor.access().id());
                    trade.delete(order.id(), version, actor.access().id());
                    return true;
                });
    }

    private OrderAdjustmentResult change(Actor actor, String orderNo, OrderAdjustmentCommand command) {
        var order = lock(orderNo, command.version());
        var review = policy.review(actor, Map.of(order.id(), order.orderNo()));
        var rules = policy.activeRules(actor, Instant.now(), true);
        // 等待订单和规则锁后重取时间，不能沿用等待前的有效期判断。
        Instant now = Instant.now();
        var capability = policy.discount(actor, order, review, rules, now);
        boolean restore = command.action() == OrderAdjustmentAction.RESTORE;
        BigDecimal amount;
        BigDecimal rate;
        Long ruleId = null;
        String ruleCode = null;
        String ruleName = null;
        if (restore) {
            if (command.ruleId() != null || command.rateBps() != null) {
                throw TradeError.RESTORE_DISCOUNT_ARGUMENTS.field(command.ruleId() != null ? "ruleId" : "rateBps");
            }
            var original = trade.initialPrice(order.id());
            if (!capability.canRestore() || original == null) {
                throw TradeError.RESTORE_DISCOUNT_BLOCKED.exception();
            }
            amount = original.payableAmount();
            rate = original.rate();
        } else {
            if (command.ruleId() == null || command.rateBps() == null) {
                throw command.ruleId() == null
                        ? TradeError.SALES_RULE_REQUIRED.field("ruleId")
                        : TradeError.SALES_RATE_REQUIRED.field("rateBps");
            }
            var rule = policy.selectedRule(order, rules, command.ruleId(), command.rateBps(), now);
            if (!capability.eligible()) {
                throw TradeError.SALES_DISCOUNT_BLOCKED.exception(capability.reason());
            }
            if (rule == null) {
                throw TradeError.SALES_DISCOUNT_UNAVAILABLE.exception();
            }
            ruleId = Long.valueOf(rule.id());
            ruleName = rule.ruleName();
            ruleCode = rule.ruleCode();
            rate = BigDecimal.valueOf(command.rateBps(), 4);
            amount = OrderOperatingPolicy.payable(order, command.rateBps());
        }
        if (OrderOperatingPolicy.club(order)) {
            var limit = review.limit(order.id());
            if (limit == null || (restore ? amount.compareTo(limit) != 0 : amount.compareTo(order.payableAmount()) >= 0)) {
                throw TradeError.SALES_DISCOUNT_UNAVAILABLE.exception();
            }
        }
        BigDecimal netGoods = amount.subtract(OrderOperatingPolicy.freight(order));
        BigDecimal discount = order.goodsAmount().subtract(netGoods);
        if (netGoods.signum() <= 0 || discount.signum() < 0) {
            throw TradeError.ORIGINAL_PRICE_INVALID.exception();
        }
        int nextPriceVersion = Math.addExact(order.pricingVersion(), 1);
        var adjustment = new OrderSalesAdjustment(order.id(), order.orderNo(), order.version(), nextPriceVersion, actor.access().id(),
                restore, order.goodsAmount(), rate, amount, discount, ruleId, ruleCode, ruleName, command.reason(),
                allocate(trade.lockPriceLines(order.id()), order.goodsAmount(), netGoods, restore ? rate : null));
        long adjustmentId = trade.adjustPrice(adjustment);
        receivables.reprice(orderNo, order.clubCode(), order.payableAmount(), amount, actor.access().id());
        if (OrderOperatingPolicy.club(order)) {
            // 等待明细、应收锁时也可能跨过截止时间。失效则随幂等记录一起回滚。
            Instant finished = Instant.now();
            var valid = policy.discount(actor, order, review, rules, finished);
            if (restore ? !valid.canRestore() : !valid.eligible()
                    || policy.selectedRule(order, rules, command.ruleId(), command.rateBps(), finished) == null) {
                throw TradeError.SALES_DISCOUNT_UNAVAILABLE.exception();
            }
        }
        return adjustmentResult(adjustmentId, adjustment);
    }

    /** 仅现金单可调价。恢复时按首版系统倍率识别来源，不能沿用变更前的销售折扣。 */
    static OrderAdjustmentResult adjustmentResult(long adjustmentId, OrderSalesAdjustment change) {
        var rate = change.rate();
        var source = OrderOperatingPolicy.discountSource(OrderSettlementMode.CASH, !change.restore(),
                rate, change.discountAmount());
        return new OrderAdjustmentResult(Long.toString(adjustmentId), change.pricingVersion(), change.payableAmount(),
                change.discountAmount(), change.version() + 1,
                rate == null ? null : rate.movePointRight(4).intValueExact(), source);
    }

    static List<OrderPriceChangeLine> allocate(List<OrderPriceBaseLine> snapshot, BigDecimal goodsAmount,
                                               BigDecimal netGoods, BigDecimal initialRate) {
        BigDecimal gross = snapshot.stream().map(line -> line.grossAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (snapshot.isEmpty() || gross.compareTo(goodsAmount) != 0
                || snapshot.stream().anyMatch(line -> line.grossAmount().signum() <= 0)) {
            throw TradeError.DISCOUNT_ALLOCATION_FAILED.exception();
        }
        // 恢复时沿用首版累计原价乘折扣率的分币顺序，避免先取整整单、再反推行折扣。
        // 历史报价没有精确折扣率时保留按已保存总额分摊的方式。
        boolean restoreQuote = initialRate != null && initialRate.signum() > 0
                && initialRate.compareTo(BigDecimal.ONE) <= 0
                && gross.multiply(initialRate).setScale(2, RoundingMode.HALF_UP).compareTo(netGoods) == 0;
        var items = new ArrayList<OrderPriceChangeLine>(snapshot.size());
        BigDecimal cumulative = BigDecimal.ZERO;
        BigDecimal paid = BigDecimal.ZERO;
        for (var line : snapshot) {
            cumulative = cumulative.add(line.grossAmount());
            BigDecimal nextPaid = restoreQuote
                    ? cumulative.multiply(initialRate).setScale(2, RoundingMode.HALF_UP)
                    : cumulative.multiply(netGoods).divide(gross, 2, RoundingMode.HALF_UP);
            BigDecimal linePayable = nextPaid.subtract(paid);
            items.add(new OrderPriceChangeLine(line.id(), linePayable, line.grossAmount().subtract(linePayable)));
            paid = nextPaid;
        }
        return List.copyOf(items);
    }

    private OrderHead lock(String number, long version) {
        if (trade.lockOrder(number) == null) {
            throw TradeError.ORDER_NOT_FOUND.exception();
        }
        var order = reads.find(number);
        if (order == null || !number.equals(order.orderNo())) {
            throw TradeError.ORDER_NOT_FOUND.exception();
        }
        if (order.version() != version) {
            throw TradeError.ORDER_VERSION_CHANGED.exception();
        }
        return order;
    }

    static void requireOrderNumber(String number) {
        if (number == null || !ORDER_NUMBER.matcher(number).matches()) {
            throw TradeError.ORDER_NUMBER_INVALID.field("orderNo");
        }
    }
}
