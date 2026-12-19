package com.rigour.mall.usecase.finance;

import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.contract.api.OrderAgreementFact;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.finance.api.OrderRefundSummary;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.InvoiceReservation;
import com.rigour.mall.finance.api.invoice.InvoiceRow;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.usecase.finance.ledger.CreditEvidence;
import com.rigour.mall.usecase.finance.ledger.LedgerPolicy;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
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
public class InvoiceEligibility {
    private final TradeOrderReads orders;
    private final TradeOrderAdministration writes;
    private final OrderAfterSaleReads afterSales;
    private final FinanceLedgers ledgers;
    private final FinanceInvoices invoices;
    private final CreditEvidence contracts;
    private final OrderFinanceReads finance;

    InvoiceEligibility(TradeOrderReads orders, TradeOrderAdministration writes, OrderAfterSaleReads afterSales,
                       FinanceLedgers ledgers, FinanceInvoices invoices, CreditEvidence contracts, OrderFinanceReads finance) {
        this.finance = finance;
        this.contracts = contracts;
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
        }
        return heads;
    }

    Map<String, BigDecimal> available(List<OrderHead> heads, String excluding) {
        var numbers = heads.stream().map(OrderHead::orderNo).toList();
        var confirmed = ledgers.lockByOrders(numbers);
        var payments = ledgers.collectionTransactions(numbers, true).stream()
                .collect(Collectors.groupingBy(LedgerTransaction::orderNo));
        var signed = contracts.load(heads, true);
        var scope = heads.stream().collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        // 未核销的账期单中也包括已全额冲减的订单，只补查缺失的账款，不按单循环查库。
        var missing = heads.stream().filter(h -> h.settlementMode() == OrderSettlementMode.CREDIT && !confirmed.containsKey(h.orderNo()))
                .collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        var unpaid = missing.isEmpty() ? Map.<Long, OrderReceivableFact>of() : finance.receivablesOnPage(missing).stream()
                .collect(Collectors.toMap(OrderReceivableFact::orderId, Function.identity()));
        var pending = afterSales.pendingOrders(scope);
        var refunds = finance.refundsOnPage(scope).stream()
                .collect(Collectors.toMap(OrderRefundSummary::orderId, Function.identity()));
        var used = invoices.reserved(numbers, excluding).stream()
                .collect(Collectors.toMap(InvoiceReservation::orderNo, Function.identity()));
        Map<String, BigDecimal> result = new HashMap<>();
        for (var head : heads) {
            var no = head.orderNo();
            var decision = evaluate(head, pending.contains(head.id()), confirmed.get(no), payments.getOrDefault(no, List.of()),
                    signed, refunds.get(head.id()), unpaid.get(head.id()));
            var available = subtractReserved(decision, used.get(no));
            if (available.reason() != null) throw BizException.stateConflict(available.reason());
            result.put(no, available.amount());
        }
        return result;
    }

    /** 订单明细未查到可展示票据时仍需核实申请占用。正式提交在锁定订单后批量复核。 */
    public Decision preview(OrderHead head, boolean pendingAfterSale, LedgerBalance bill,
                            List<LedgerTransaction> entries, Map<Long, OrderAgreementFact> signed,
                            OrderRefundSummary refund, OrderReceivableFact receivable) {
        var decision = evaluate(head, pendingAfterSale, bill, entries, signed, refund, receivable);
        if (decision.reason() != null) return decision;
        var used = invoices.reserved(List.of(head.orderNo()), null).stream().findFirst().orElse(null);
        return subtractReserved(decision, used);
    }

    /** 撤销与退货重试同样保留未解除的开票占用。不能仅检查有完整展示资料的发票。 */
    public boolean blocksRefund(OrderHead head) {
        return !invoices.reserved(List.of(head.orderNo()), null).isEmpty()
                || !finance.invoices(Map.of(head.id(), head.orderNo())).isEmpty();
    }

    private static Decision subtractReserved(Decision decision, InvoiceReservation used) {
        if (decision.reason() != null || used == null) return decision;
        if (!used.allocationValid()) return Decision.blocked(InvoiceBlockReason.ALLOCATION);
        var free = decision.amount().subtract(used.amount());
        return free.signum() <= 0 ? Decision.blocked(InvoiceBlockReason.NO_BALANCE) : new Decision(free, null);
    }

    /** 单笔净额和拦截原因。前台提示、申请与登记共用，写入前还要加锁并减去已有申请占用。 */
    public record Decision(BigDecimal amount, String reason) {
        private static Decision blocked(String reason) {
            return new Decision(BigDecimal.ZERO, reason);
        }
    }

    private static Decision evaluate(OrderHead head, boolean pendingAfterSale, LedgerBalance bill,
                                    List<LedgerTransaction> entries, Map<Long, OrderAgreementFact> signed,
                                    OrderRefundSummary refund, OrderReceivableFact receivable) {
        if (head.displayStatus() != OrderFulfillmentStatus.COMPLETED) {
            return Decision.blocked(InvoiceBlockReason.unfinished(head));
        }
        if (refund != null && refund.pending()) return Decision.blocked(InvoiceBlockReason.REFUND_PENDING);
        if (refund != null && refund.failed()) return Decision.blocked(InvoiceBlockReason.REFUND_FAILED);
        if (pendingAfterSale) return Decision.blocked(InvoiceBlockReason.AFTER_SALE);
        if (bill == null) {
            if (head.settlementMode() == OrderSettlementMode.CREDIT && receivable != null
                    && "CLOSED".equals(receivable.status()) && receivable.receivedAmount().signum() == 0
                    && receivable.adjustedAmount().compareTo(receivable.receivableAmount()) == 0
                    && CreditEvidence.matchesBill(head, receivable.clubCode(), receivable.receivableAmount(), BigDecimal.ZERO)) {
                return Decision.blocked(InvoiceBlockReason.CREDIT_ADJUSTED);
            }
            return Decision.blocked(InvoiceBlockReason.unconfirmed(head));
        }
        if (!LedgerPolicy.matchesAmount(bill, head) || !Objects.equals(head.clubCode(), bill.clubCode())) {
            return Decision.blocked("收款记录与订单信息不一致，请联系财务核对后再申请开票");
        }
        // 账期退货已冲减应收。现金原核销不变，只扣除同一原支付已成功退回的金额。
        var returned = refund == null ? BigDecimal.ZERO : refund.refundedAmount();
        if (returned.signum() < 0 || returned.compareTo(bill.amount()) > 0) {
            return Decision.blocked(InvoiceBlockReason.REFUND_FAILED);
        }
        if (head.settlementMode() == OrderSettlementMode.CASH) {
            if (entries.size() > 1) return Decision.blocked(InvoiceBlockReason.CASH_MULTIPLE);
            boolean matched = returned.signum() > 0
                    ? LedgerPolicy.cashEvidence(bill, head, entries) && entries.getFirst().originalReceipt()
                    : LedgerPolicy.cashMatched(bill, head, entries);
            if (!matched || bill.receiptNo() == null || !entries.getFirst().transactionNo().equals(bill.receiptTransactionNo())) {
                return Decision.blocked(InvoiceBlockReason.CASH_MISMATCH);
            }
        } else {
            String reason = CreditEvidence.warning(head, bill.dueDate(), signed);
            if (reason != null) return Decision.blocked(reason);
            if (head.paymentStage() != OrderPaymentStage.RELEASED) return Decision.blocked("账期订单尚未放行");
            // 账期线下核销可无在线流水。发生在线退款时必须能追溯到同一笔足额核销。
            if (entries.size() > 1 || entries.isEmpty() && returned.signum() > 0
                    || !entries.isEmpty() && !creditPaymentMatches(head, bill, entries.getFirst(), returned.signum() > 0)) {
                return Decision.blocked("账期收款流水与原单核销不一致，请核对后再申请开票");
            }
        }
        var net = bill.amount().subtract(returned);
        return net.signum() == 0 ? Decision.blocked(InvoiceBlockReason.FULL_REFUND) : new Decision(net, null);
    }

    private static boolean creditPaymentMatches(OrderHead order, LedgerBalance bill, LedgerTransaction entry, boolean refunded) {
        return (refunded ? entry.originalReceipt() : entry.verified())
                && bill.receiptNo() != null && FinanceNumber.validExternalSerial(entry.transactionNo())
                && entry.transactionNo().equals(bill.receiptTransactionNo()) && order.orderNo().equals(entry.orderNo())
                && entry.amount().compareTo(bill.amount()) == 0 && entry.pricingVersion() != null
                && entry.pricingVersion().equals(order.pricingVersion()) && entry.paidAt() != null && entry.checkedAt() != null
                && !entry.paidAt().isBefore(order.createdAt()) && !entry.paidAt().isAfter(entry.checkedAt());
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
