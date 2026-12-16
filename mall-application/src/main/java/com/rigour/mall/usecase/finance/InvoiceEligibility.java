package com.rigour.mall.usecase.finance;

import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.invoice.InvoiceReservation;
import java.util.HashMap;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** 申请和出票共用同一资格检查，按单号固定顺序加锁，跨主体合并一律拒绝。 */
@Service
class InvoiceEligibility {
    private final TradeOrderReads orders;
    private final TradeOrderAdministration writes;
    private final OrderAfterSaleReads afterSales;
    private final FinanceLedgers ledgers;
    private final FinanceInvoices invoices;

    InvoiceEligibility(TradeOrderReads orders, TradeOrderAdministration writes, OrderAfterSaleReads afterSales,
                       FinanceLedgers ledgers, FinanceInvoices invoices) {
        this.orders = orders;
        this.writes = writes;
        this.afterSales = afterSales;
        this.ledgers = ledgers;
        this.invoices = invoices;
    }

    List<OrderHead> lock(List<String> numbers, String owner) {
        if (numbers == null || numbers.isEmpty() || numbers.size() > 50
                || numbers.stream().anyMatch(s -> s == null || !s.matches("[A-Za-z0-9_-]{1,32}"))
                || numbers.stream().distinct().count() != numbers.size()) {
            throw BizException.badRequest("请选择 1 至 50 笔不同的有效订单");
        }
        var sorted = numbers.stream().sorted().toList();
        for (String no : sorted) {
            if (writes.lockOrder(no) == null) throw BizException.notFound("订单不存在或无权开票");
        }
        var byNo = orders.heads(sorted).stream().collect(Collectors.toMap(OrderHead::orderNo, Function.identity()));
        if (!byNo.keySet().containsAll(sorted)) throw BizException.notFound("订单不存在或无权开票");
        var heads = sorted.stream().map(byNo::get).toList();
        var first = heads.getFirst();
        for (var head : heads) {
            if (owner != null && !owner.equals(head.userNo())) throw BizException.notFound("订单不存在或无权开票");
            if (!Objects.equals(first.clubCode(), head.clubCode()) || !first.userNo().equals(head.userNo())) {
                throw BizException.stateConflict("仅支持同一申请人、同一采购主体合开");
            }
            if (head.displayStatus() != OrderFulfillmentStatus.COMPLETED) throw BizException.stateConflict("订单尚未完成");
        }
        Map<Long, String> scope = heads.stream().collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        if (!afterSales.pendingOrders(scope).isEmpty()) throw BizException.stateConflict("请先处理未结束的售后");
        return heads;
    }

    Map<String, BigDecimal> available(List<OrderHead> heads, String excluding) {
        var numbers = heads.stream().map(OrderHead::orderNo).toList();
        var confirmed = ledgers.lockByOrders(numbers);
        var used = invoices.reserved(numbers, excluding).stream()
                .collect(Collectors.toMap(InvoiceReservation::orderNo, InvoiceReservation::amount));
        Map<String, BigDecimal> result = new HashMap<>();
        for (var head : heads) {
            var bill = confirmed.get(head.orderNo());
            if (bill == null || bill.amount().compareTo(head.payableAmount()) > 0
                    || !Objects.equals(head.clubCode(), bill.clubCode())) {
                throw BizException.stateConflict(head.settlementMode() == OrderSettlementMode.CASH
                        ? "微信支付尚未全额核销" : "财务尚未确认全额收款");
            }
            var free = bill.amount().subtract(used.getOrDefault(head.orderNo(), BigDecimal.ZERO));
            if (free.signum() <= 0) throw BizException.stateConflict("订单没有可开余额，请核对已有申请");
            result.put(head.orderNo(), free);
        }
        return result;
    }

    List<InvoiceAllocation> recheck(String no, BigDecimal total) {
        var items = invoices.allocations(List.of(no));
        var heads = lock(items.stream().map(InvoiceAllocation::orderNo).toList(), null);
        var available = available(heads, no);
        Map<String, BigDecimal> amounts = items.stream().collect(Collectors.toMap(InvoiceAllocation::orderNo, InvoiceAllocation::amount));
        for (var head : heads) {
            var amount = amounts.get(head.orderNo());
            if (amount.signum() <= 0 || amount.compareTo(available.get(head.orderNo())) > 0) {
                throw BizException.stateConflict("可开余额已变动，请核对申请");
            }
        }
        if (amounts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(total) != 0) {
            throw BizException.stateConflict("开票分摊与申请金额不一致");
        }
        return items;
    }
}
