package com.rigour.mall.usecase.trade;

import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.catalog.api.cash.CashOrderRule;
import com.rigour.mall.catalog.api.cash.CashOrderRules;
import com.rigour.mall.contract.api.OrderContractReads;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.usecase.trade.view.OrderDiscountInfo;
import com.rigour.mall.usecase.trade.view.OrderDiscountOption;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 同一套订单操作门禁用于列表、详情和提交。 */
@Component
class OrderOperatingPolicy {
    // 规则可配置 1 至 10 折，订单只能从下列销售档位和规则授权区间的交集中选取。
    private static final int MIN_SALES_RATE = 9500;
    private static final int MAX_SALES_RATE = 9900;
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

    Set<Long> blocked(Actor actor, Map<Long, String> orders) {
        if (orders.isEmpty() || !AdminOrderPermissions.allowed(actor, AdminOrderPermissions.ADJUST)
                && !AdminOrderPermissions.allowed(actor, AdminOrderPermissions.DELETE)) {
            return Set.of();
        }
        var orderIds = List.copyOf(orders.keySet());
        var blocked = new HashSet<>(finance.financialActivityOrders(orders));
        blocked.addAll(supply.operationalOrders(orders));
        blocked.addAll(afterSale.activityOrders(orders));
        contracts.agreementsOnPage(orders).forEach(row -> blocked.add(row.orderId()));
        blocked.addAll(trade.activityOrders(orderIds));
        return blocked;
    }

    List<CashOrderRule> activeRules(Actor actor, Instant now, boolean lock) {
        return AdminOrderPermissions.allowed(actor, AdminOrderPermissions.ADJUST)
                ? rules.activeSalesRules(now, lock) : List.of();
    }

    OrderDiscountInfo discount(Actor actor, OrderHead order, boolean related, List<CashOrderRule> activeRules, Instant now) {
        if (!AdminOrderPermissions.allowed(actor, AdminOrderPermissions.ADJUST)) {
            return new OrderDiscountInfo(false, false, "缺少订单销售折扣权限", List.of());
        }
        String invalid = priceBlock(order, related, now);
        if (invalid != null) {
            return new OrderDiscountInfo(false, false, invalid, List.of());
        }
        var matching = activeRules.stream().filter(rule -> covers(order, rule)).toList();
        var options = new ArrayList<OrderDiscountOption>();
        for (int rate = MIN_SALES_RATE; rate <= MAX_SALES_RATE; rate += SALES_STEP) {
            for (var rule : matching) {
                if (authorizes(rule, rate)) {
                    options.add(new OrderDiscountOption(rate, rule.id(), rule.ruleName(), payable(order, rate),
                            rule.ruleCode(), rule.minOrderAmount()));
                    break;
                }
            }
        }
        boolean restore = "SALES_ADJUST".equals(order.discountVersionSource());
        String reason = null;
        if (activeRules.isEmpty()) {
            reason = "暂无已生效且当前处于有效期的现金折扣规则。";
        } else if (matching.isEmpty()) {
            reason = "订单未满足当前规则的最低消费金额或收货地区条件。";
        } else if (options.isEmpty()) {
            reason = "命中规则未授权9.5–9.9折范围内的可选值，请核对折扣规则。";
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

    CashOrderRule selectedRule(OrderHead order, List<CashOrderRule> activeRules, String ruleId, int rate) {
        if (rate < MIN_SALES_RATE || rate > MAX_SALES_RATE || rate % SALES_STEP != 0) {
            return null;
        }
        return activeRules.stream().filter(rule -> rule.id().equals(ruleId) && covers(order, rule) && authorizes(rule, rate))
                .findFirst().orElse(null);
    }

    static BigDecimal payable(OrderHead order, int rate) {
        return order.goodsAmount().multiply(BigDecimal.valueOf(rate, 4)).setScale(2, RoundingMode.HALF_UP)
                .add(freight(order));
    }

    static BigDecimal freight(OrderHead order) {
        return order.freightAmount() == null ? BigDecimal.ZERO : order.freightAmount();
    }

    private static boolean authorizes(CashOrderRule rule, int rate) {
        return rate >= rule.salesMinRateBps() && rate <= rule.salesMaxRateBps();
    }

    private static boolean covers(OrderHead order, CashOrderRule rule) {
        return order.goodsAmount().compareTo(rule.minOrderAmount()) >= 0
                && (rule.provinceCodes().isEmpty() || order.provinceCode() != null && rule.provinceCodes().contains(order.provinceCode()))
                && (rule.cityCodes().isEmpty() || order.cityCode() != null && rule.cityCodes().contains(order.cityCode()));
    }

    private static String priceBlock(OrderHead order, boolean related, Instant now) {
        if (order.settlementMode() != OrderSettlementMode.CASH) {
            return "账期订单不支持销售折扣";
        }
        if (order.workflowStatus() != OrderWorkflowStatus.PENDING_PAY || order.paidAt() != null) {
            return "仅待支付的现金订单可以调价，请刷新订单核对支付状态";
        }
        if (related) {
            return "订单已有付款、履约等关联业务记录，不能调价";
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
