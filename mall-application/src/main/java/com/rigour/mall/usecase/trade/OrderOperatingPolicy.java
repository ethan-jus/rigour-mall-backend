package com.rigour.mall.usecase.trade;

import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.catalog.api.cash.CashOrderRule;
import com.rigour.mall.catalog.api.cash.CashOrderRules;
import com.rigour.mall.contract.api.OrderContractReads;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPriceApproval;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.usecase.trade.view.OrderDiscountInfo;
import com.rigour.mall.usecase.trade.view.OrderDiscountOption;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 同一套订单操作门禁用于列表、详情和提交。 */
@Component
class OrderOperatingPolicy {
    // 销售按当前匹配规则授权范围选择，1 至 10 折为配置边界，步长为 0.1 折。
    private static final int MIN_SALES_RATE = 1000;
    private static final int MAX_SALES_RATE = 10000;
    private static final int SALES_STEP = 100;

    private final OrderFinanceReads finance;
    private final OrderSupplyReads supply;
    private final OrderAfterSaleReads afterSale;
    private final OrderContractReads contracts;
    private final TradeOrderAdministration trade;
    private final CashOrderRules rules;

    OrderOperatingPolicy(OrderFinanceReads finance, OrderSupplyReads supply, OrderAfterSaleReads afterSale,
                         OrderContractReads contracts, TradeOrderAdministration trade, CashOrderRules rules) {
        this.finance = finance;
        this.supply = supply;
        this.afterSale = afterSale;
        this.contracts = contracts;
        this.trade = trade;
        this.rules = rules;
    }

    /** 保留历史核验与新单首价的删除保护，销售改价上限须与首版报价相符。 */
    record Review(Set<Long> downstream, Map<Long, OrderPriceApproval> approvals,
                  Map<Long, OrderReceivableFact> bills) {
        boolean blocksDeletion(long id) {
            return downstream.contains(id) || approvals.containsKey(id);
        }

        BigDecimal limit(long id) {
            var approval = approvals.get(id);
            return approval == null ? null : approval.cashLimit();
        }

        boolean allowsClubPricing(OrderHead order) {
            var limit = limit(order.id());
            var bill = bills.get(order.id());
            return limit != null && order.payableAmount().compareTo(limit) <= 0
                    && bill != null && order.clubCode() != null && order.clubCode().equals(bill.clubCode())
                    && order.payableAmount().compareTo(bill.receivableAmount()) == 0;
        }
    }

    Review review(Actor actor, Map<Long, String> orders) {
        boolean adjust = AdminOrderPermissions.allowed(actor, AdminOrderPermissions.ADJUST);
        if (orders.isEmpty() || !adjust && !AdminOrderPermissions.allowed(actor, AdminOrderPermissions.DELETE)) {
            return new Review(Set.of(), Map.of(), Map.of());
        }
        var downstream = activityOrders(orders);
        var approvals = new HashMap<Long, OrderPriceApproval>();
        var candidates = new HashMap<Long, String>();
        for (var approval : trade.priceApprovals(List.copyOf(orders.keySet()))) {
            long id = approval.orderId();
            approvals.put(id, approval);
            if (adjust && approval.cashLimit() != null && !downstream.contains(id)) {
                candidates.put(id, orders.get(id));
            }
        }
        var bills = new HashMap<Long, OrderReceivableFact>();
        if (!candidates.isEmpty()) {
            // 失败或关闭的支付也锁定改价，不影响取消、重新支付和超时关闭的原有判断。
            finance.cashPaymentAttempts(candidates).forEach(candidates::remove);
        }
        if (!candidates.isEmpty()) {
            var seen = new HashSet<Long>();
            for (var bill : finance.receivablesOnPage(candidates)) {
                if (seen.add(bill.orderId())) bills.put(bill.orderId(), bill);
                else bills.remove(bill.orderId());
            }
        }
        return new Review(downstream, approvals, bills);
    }

    /** 发起付款、下单人撤销未付现金单、超时关闭均保留客户原始授权。下单前的短信授权不等同于支付、签约或发货。 */
    boolean hasSettlementActivity(OrderHead head) {
        return !activityOrders(Map.of(head.id(), head.orderNo())).isEmpty();
    }

    private Set<Long> activityOrders(Map<Long, String> orders) {
        var orderIds = List.copyOf(orders.keySet());
        var blocked = new HashSet<>(finance.financialActivityOrders(orders));
        blocked.addAll(supply.operationalOrders(orders));
        blocked.addAll(afterSale.activityOrders(orders));
        contracts.agreementsOnPage(orders).forEach(row -> blocked.add(row.orderId()));
        blocked.addAll(trade.fulfillmentActivityOrders(orderIds));
        return blocked;
    }

    List<CashOrderRule> activeRules(Actor actor, Instant now, boolean lock) {
        return AdminOrderPermissions.allowed(actor, AdminOrderPermissions.ADJUST)
                ? rules.activeSalesRules(now, lock) : List.of();
    }

    OrderDiscountInfo discount(Actor actor, OrderHead order, Review review, List<CashOrderRule> activeRules, Instant now) {
        if (!AdminOrderPermissions.allowed(actor, AdminOrderPermissions.ADJUST)) {
            return new OrderDiscountInfo(false, false, "缺少订单销售折扣权限", List.of());
        }
        String invalid = priceBlock(order, review, now);
        if (invalid != null) {
            return new OrderDiscountInfo(false, false, invalid, List.of());
        }
        var matching = activeRules.stream().filter(rule -> current(rule, now) && covers(order, rule)).toList();
        var options = new ArrayList<OrderDiscountOption>();
        for (int rate = MIN_SALES_RATE; rate <= MAX_SALES_RATE && !matching.isEmpty(); rate += SALES_STEP) {
            for (var rule : matching) {
                if (authorizes(rule, rate)) {
                    var amount = payable(order, rate);
                    if (validPrice(order, amount)) {
                        options.add(new OrderDiscountOption(rate, rule.id(), rule.ruleName(), amount,
                                rule.ruleCode(), rule.minOrderAmount()));
                    }
                    break;
                }
            }
        }
        boolean restore = "SALES_ADJUST".equals(order.discountVersionSource())
                && (!club(order) || !matching.isEmpty() && order.payableAmount().compareTo(review.limit(order.id())) < 0);
        String reason = null;
        if (activeRules.isEmpty()) {
            reason = "暂无已生效且当前处于有效期的现金折扣规则。";
        } else if (matching.isEmpty()) {
            reason = "订单未满足当前规则的最低消费金额或收货地区条件。";
        } else if (options.isEmpty()) {
            reason = club(order) && restore ? "当前没有更低的可选金额，可恢复至首次确认金额。"
                    : "没有可用的销售折扣，请核对规则授权区间和折后应付金额。";
        }
        return new OrderDiscountInfo(!options.isEmpty(), restore, reason, List.copyOf(options));
    }

    List<String> actions(Actor actor, OrderHead order, boolean related, OrderDiscountInfo discount) {
        var actions = new ArrayList<>(List.of("VIEW_ORDER"));
        if (AdminOrderPermissions.allowed(actor, AdminOrderPermissions.EXPORT)) {
            actions.add("EXPORT_ORDER");
        }
        if (mayDelete(actor, order, related)) {
            actions.add("DELETE_ORDER");
        }
        if (discount.eligible() || discount.canRestore()) {
            actions.add("EDIT_ORDER");
            actions.add("SET_SALES_DISCOUNT");
        }
        return List.copyOf(actions);
    }

    boolean mayDelete(Actor actor, OrderHead order, boolean related) {
        return AdminOrderPermissions.allowed(actor, AdminOrderPermissions.DELETE) && !related
                && order.settlementMode() == OrderSettlementMode.CASH && order.paidAt() == null
                && (order.workflowStatus() == OrderWorkflowStatus.PENDING_PAY
                    || order.workflowStatus() == OrderWorkflowStatus.CLOSED || order.workflowStatus() == OrderWorkflowStatus.CANCELLED);
    }

    CashOrderRule selectedRule(OrderHead order, List<CashOrderRule> activeRules, String ruleId, int rate, Instant now) {
        if (rate < MIN_SALES_RATE || rate > MAX_SALES_RATE || rate % SALES_STEP != 0
                || !validPrice(order, payable(order, rate))) {
            return null;
        }
        return activeRules.stream().filter(rule -> rule.id().equals(ruleId) && current(rule, now)
                        && covers(order, rule) && authorizes(rule, rate))
                .findFirst().orElse(null);
    }

    /** 改价回执、管理端和小程序按同一份成交版本展示折扣来源。 */
    static String discountSource(OrderHead order) {
        return discountSource(order.settlementMode(), "SALES_ADJUST".equals(order.discountVersionSource()),
                order.discountRate(), order.discountAmount());
    }

    static String discountSource(OrderSettlementMode mode, boolean salesAdjusted,
                                 BigDecimal rate, BigDecimal discountAmount) {
        // 分币舍入可使优惠额为零。先认成交版本的折扣，历史缺失倍率时保留原有金额判断。
        boolean discounted = rate != null && rate.signum() > 0 && rate.compareTo(BigDecimal.ONE) < 0;
        if (!discounted && discountAmount.signum() <= 0) {
            return "NONE";
        }
        if (salesAdjusted) {
            return "SALES_OVERRIDE";
        }
        return mode == OrderSettlementMode.CASH ? "CASH_DEFAULT" : "NONE";
    }

    static BigDecimal payable(OrderHead order, int rate) {
        return order.goodsAmount().multiply(BigDecimal.valueOf(rate, 4)).setScale(2, RoundingMode.HALF_UP)
                .add(freight(order));
    }

    static BigDecimal freight(OrderHead order) {
        return order.freightAmount() == null ? BigDecimal.ZERO : order.freightAmount();
    }

    static boolean club(OrderHead order) {
        return "CLUB".equals(order.orderType()) || order.clubCode() != null;
    }

    static boolean validPrice(OrderHead order, BigDecimal amount) {
        return amount.compareTo(freight(order)) > 0 && (!club(order) || amount.compareTo(order.payableAmount()) < 0);
    }

    static boolean current(CashOrderRule rule, Instant now) {
        return rule.enabled() && !now.isBefore(rule.validFrom()) && (rule.validTo() == null || now.isBefore(rule.validTo()));
    }

    private static boolean authorizes(CashOrderRule rule, int rate) {
        return rule.salesMinRateBps() != null && rule.salesMaxRateBps() != null
                && rate >= rule.salesMinRateBps() && rate <= rule.salesMaxRateBps();
    }

    private static boolean covers(OrderHead order, CashOrderRule rule) {
        return order.goodsAmount().compareTo(rule.minOrderAmount()) >= 0
                && (rule.provinceCodes().isEmpty() || order.provinceCode() != null && rule.provinceCodes().contains(order.provinceCode()))
                && (rule.cityCodes().isEmpty() || order.cityCode() != null && rule.cityCodes().contains(order.cityCode()));
    }

    private static String priceBlock(OrderHead order, Review review, Instant now) {
        if (order.settlementMode() != OrderSettlementMode.CASH) {
            return "账期订单不支持销售折扣";
        }
        if (order.workflowStatus() != OrderWorkflowStatus.PENDING_PAY || order.paidAt() != null) {
            return "仅待支付的现金订单可以调价，请刷新订单核对支付状态";
        }
        if (review.downstream().contains(order.id()) || !club(order) && review.approvals().containsKey(order.id())) {
            return "订单已有关联业务，不能调价，请核对下单授权、支付或履约等记录";
        }
        if (club(order) && (order.payExpireAt() == null || !review.allowsClubPricing(order))) {
            return "俱乐部订单缺少有效的降价授权或匹配的未收应收，或已有支付尝试";
        }
        if (order.payExpireAt() != null && !order.payExpireAt().toInstant(ZoneOffset.UTC).isAfter(now)) {
            return "订单支付期限已过，不能修改成交金额";
        }
        if (order.pricingVersion() == null || order.goodsAmount().signum() <= 0) {
            return "缺少可核验的原始金额或报价版本";
        }
        return null;
    }
}
