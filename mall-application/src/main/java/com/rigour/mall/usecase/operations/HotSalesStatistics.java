package com.rigour.mall.usecase.operations;

import com.rigour.mall.contract.api.OrderAgreementFact;
import com.rigour.mall.contract.api.OrderContractReads;
import com.rigour.mall.finance.api.OrderCashPaymentRead;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.finance.api.OrderRefundSummary;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.trade.OrderPaymentFacts;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 首页热销成交订单数统计。按不同订单数计，同单同货架商品只计 1 次：
 * 现金单核验支付事实，账期单合同已签即计入；排除整单全退/全额退款完成，部分退款不扣减。
 */
@Service
@Transactional(readOnly = true)
public class HotSalesStatistics {
    private static final int BATCH = 500;
    private static final OrderReadFilters ALL_ORDERS = new OrderReadFilters(
            null, List.of(), List.of(), null, null, null, null, null, null, null);

    private final TradeOrderReads orders;
    private final OrderFinanceReads finance;
    private final OrderContractReads contracts;

    public HotSalesStatistics(TradeOrderReads orders, OrderFinanceReads finance, OrderContractReads contracts) {
        this.orders = orders;
        this.finance = finance;
        this.contracts = contracts;
    }

    /** 按在售货架编号返回成交订单数；没有成交的商品不出现在结果中。 */
    public Map<String, Long> countsBySaleProduct() {
        Map<String, Set<Long>> counted = new HashMap<>();
        LocalDateTime before = null;
        long beforeId = 0;
        while (true) {
            var batch = orders.paymentCandidates(ALL_ORDERS, before, beforeId, BATCH);
            if (batch.isEmpty()) {
                break;
            }
            var last = batch.getLast();
            before = last.createdAt();
            beforeId = last.id();
            accumulate(batch, counted);
            if (batch.size() < BATCH) {
                break;
            }
        }
        Map<String, Long> counts = new HashMap<>(counted.size());
        counted.forEach((product, orderIds) -> counts.put(product, (long) orderIds.size()));
        return counts;
    }

    private void accumulate(List<OrderPaymentCandidate> batch, Map<String, Set<Long>> counted) {
        Map<Long, String> all = new LinkedHashMap<>();
        Map<Long, String> cashOrders = new LinkedHashMap<>();
        Map<Long, String> creditOrders = new LinkedHashMap<>();
        for (var row : batch) {
            all.put(row.id(), row.orderNo());
            if (row.settlementMode() == OrderSettlementMode.CASH) {
                cashOrders.put(row.id(), row.orderNo());
            } else {
                creditOrders.put(row.id(), row.orderNo());
            }
        }
        var cashPayments = cashOrders.isEmpty() ? Map.<String, OrderCashPaymentRead>of()
                : finance.cashPaymentsOnPage(cashOrders).stream()
                        .collect(Collectors.toMap(OrderCashPaymentRead::orderNo, Function.identity(), (a, b) -> a));
        var agreements = creditOrders.isEmpty() ? Map.<Long, OrderAgreementFact>of()
                : contracts.agreementsOnPage(creditOrders).stream()
                        .collect(Collectors.toMap(OrderAgreementFact::orderId, Function.identity(), (a, b) -> a));
        var refunds = finance.refundsOnPage(all).stream()
                .collect(Collectors.toMap(OrderRefundSummary::orderId, Function.identity(), (a, b) -> a));
        var receivables = creditOrders.isEmpty() ? Map.<Long, OrderReceivableFact>of()
                : finance.receivablesOnPage(creditOrders).stream()
                        .collect(Collectors.toMap(OrderReceivableFact::orderId, Function.identity(), (a, b) -> a));
        List<Long> countedIds = new ArrayList<>();
        for (var order : batch) {
            boolean countedOrder;
            if (order.settlementMode() == OrderSettlementMode.CASH) {
                countedOrder = OrderPaymentFacts.cashPaid(order, cashPayments.get(order.orderNo()));
                if (countedOrder) {
                    var refund = refunds.get(order.id());
                    countedOrder = !OrderPaymentFacts.fullyRefunded(
                            refund == null ? null : refund.refundedAmount(), order.payableAmount());
                }
            } else {
                var agreement = agreements.get(order.id());
                countedOrder = agreement != null && "SIGNED".equals(agreement.status())
                        && agreement.signedAt() != null
                        && !OrderPaymentFacts.fullyReduced(receivables.get(order.id()), order.payableAmount());
            }
            if (countedOrder) {
                countedIds.add(order.id());
            }
        }
        if (countedIds.isEmpty()) {
            return;
        }
        for (var line : orders.saleLines(countedIds)) {
            counted.computeIfAbsent(line.saleProductNo(), key -> new HashSet<>()).add(line.orderId());
        }
    }
}
