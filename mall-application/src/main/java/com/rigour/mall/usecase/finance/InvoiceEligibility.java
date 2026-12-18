package com.rigour.mall.usecase.finance;

import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.InvoiceReservation;
import com.rigour.mall.finance.api.invoice.InvoiceRow;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.math.BigDecimal;
import java.util.HashMap;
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
            throw BizException.badRequest("orderNos", "请选择 1 至 50 笔不同的有效订单");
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
            if (head.displayStatus() != OrderFulfillmentStatus.COMPLETED) throw BizException.stateConflict(InvoiceBlockReason.unfinished(head));
        }
        Map<Long, String> scope = heads.stream().collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        if (!afterSales.pendingOrders(scope).isEmpty()) throw BizException.stateConflict(InvoiceBlockReason.AFTER_SALE);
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
            if (bill == null) throw BizException.stateConflict(InvoiceBlockReason.unconfirmed(head));
            if (bill.amount().compareTo(head.payableAmount()) > 0 || !Objects.equals(head.clubCode(), bill.clubCode())) {
                throw BizException.stateConflict("收款记录与订单信息不一致，请联系财务核对后再申请开票");
            }
            var free = bill.amount().subtract(used.getOrDefault(head.orderNo(), BigDecimal.ZERO));
            if (free.signum() <= 0) throw BizException.stateConflict(InvoiceBlockReason.NO_BALANCE);
            result.put(head.orderNo(), free);
        }
        return result;
    }

    List<InvoiceAllocation> recheck(InvoiceRow request) {
        var items = invoices.allocations(List.of(request.requestNo()));
        var heads = lock(items.stream().map(InvoiceAllocation::orderNo).toList(), null);
        // lock 已核对全部订单属于同一会员和主体，这里再与原申请比对，财务经办人无需是下单人。
        var first = heads.getFirst();
        if (!first.userNo().equals(request.userNo()) || !Objects.equals(first.clubCode(), request.clubCode())) {
            throw BizException.stateConflict("申请人或俱乐部与关联订单不一致，请核对原开票申请");
        }
        var available = available(heads, request.requestNo());
        Map<String, BigDecimal> amounts = items.stream().collect(Collectors.toMap(InvoiceAllocation::orderNo, InvoiceAllocation::amount));
        for (var head : heads) {
            var amount = amounts.get(head.orderNo());
            if (amount.signum() <= 0 || amount.compareTo(available.get(head.orderNo())) > 0) {
                throw BizException.stateConflict("可开余额已变动，请核对申请");
            }
        }
        if (amounts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(request.totalAmount()) != 0) {
            throw BizException.stateConflict("开票分摊与申请金额不一致");
        }
        return items;
    }
}
