package com.rigour.mall.usecase.finance;

import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.contract.api.OrderAgreementFact;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.finance.api.OrderRefundSummary;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.InvoiceReservation;
import com.rigour.mall.finance.api.invoice.InvoiceRow;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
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
            throw FinanceError.INVOICE_ORDERS_INVALID.field("orderNos");
        }
        var sorted = numbers.stream().sorted().toList();
        for (String no : sorted) {
            if (writes.lockOrder(no) == null) throw FinanceError.INVOICE_ORDER_UNAVAILABLE.exception();
        }
        var byNo = orders.heads(sorted).stream().collect(Collectors.toMap(OrderHead::orderNo, Function.identity()));
        if (!byNo.keySet().containsAll(sorted)) throw FinanceError.INVOICE_ORDER_UNAVAILABLE.exception();
        var heads = sorted.stream().map(byNo::get).toList();
        var first = heads.getFirst();
        for (var head : heads) {
            if (owner != null && !owner.equals(head.userNo())) throw FinanceError.INVOICE_ORDER_UNAVAILABLE.exception();
            if (!Objects.equals(first.clubCode(), head.clubCode()) || !first.userNo().equals(head.userNo())) {
                throw FinanceError.INVOICE_MIXED_OWNERS.exception();
            }
        }
        return heads;
    }

    Map<String, BigDecimal> available(List<OrderHead> heads, String excluding) {
        var decisions = evaluateBatch(heads, excluding, true);
        Map<String, BigDecimal> result = new HashMap<>();
        for (var head : heads) {
            var available = decisions.get(head.orderNo());
            if (available.error() != null) throw available.error().exception();
            result.put(head.orderNo(), available.amount());
        }
        return result;
    }

    /** 待申请列表按同一快照批量计算，展示结果不替代提交时的加锁复核。 */
    public Map<String, Decision> previewBatch(List<OrderHead> heads) {
        return heads.isEmpty() ? Map.of() : evaluateBatch(heads, null, false);
    }

    private Map<String, Decision> evaluateBatch(List<OrderHead> heads, String excluding, boolean lock) {
        var numbers = heads.stream().map(OrderHead::orderNo).toList();
        var confirmed = lock ? ledgers.lockByOrders(numbers) : ledgers.confirmedByOrders(numbers);
        var payments = ledgers.collectionTransactions(numbers, lock).stream()
                .collect(Collectors.groupingBy(LedgerTransaction::orderNo));
        var signed = contracts.load(heads, lock);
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
        Map<String, Decision> result = new HashMap<>();
        for (var head : heads) {
            var no = head.orderNo();
            var decision = evaluate(head, pending.contains(head.id()), confirmed.get(no), payments.getOrDefault(no, List.of()),
                    signed, refunds.get(head.id()), unpaid.get(head.id()));
            result.put(no, subtractReserved(head, decision, used.get(no)));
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
        return subtractReserved(head, decision, used);
    }

    /** 撤销与退货重试同样保留未解除的开票占用。不能仅检查有完整展示资料的发票。 */
    public boolean blocksRefund(OrderHead head) {
        return !invoices.reserved(List.of(head.orderNo()), null).isEmpty()
                || !finance.invoices(Map.of(head.id(), head.orderNo())).isEmpty();
    }

    private static Decision subtractReserved(OrderHead head, Decision decision, InvoiceReservation used) {
        if (decision.reason() != null || used == null) return decision;
        if (!used.allocationValid() || !Objects.equals(used.userNo(), head.userNo())
                || !Objects.equals(used.clubCode(), head.clubCode())) {
            return Decision.blocked(FinanceError.INVOICE_BLOCK_ALLOCATION);
        }
        var free = decision.amount().subtract(used.amount());
        return free.signum() <= 0 ? Decision.blocked(FinanceError.INVOICE_BLOCK_NO_BALANCE) : new Decision(free, null);
    }

    /** 单笔净额和拦截原因。前台提示、申请与登记共用，写入前还要加锁并减去已有申请占用。 */
    public record Decision(BigDecimal amount, FinanceError error) {
        public String reason() {
            return error == null ? null : error.detail();
        }

        private static Decision blocked(FinanceError error) {
            return new Decision(BigDecimal.ZERO, error);
        }
    }

    private static Decision evaluate(OrderHead head, boolean pendingAfterSale, LedgerBalance bill,
                                    List<LedgerTransaction> entries, Map<Long, OrderAgreementFact> signed,
                                    OrderRefundSummary refund, OrderReceivableFact receivable) {
        if (head.displayStatus() != OrderFulfillmentStatus.COMPLETED) {
            return Decision.blocked(InvoiceBlockReason.unfinishedError(head));
        }
        if (refund != null && refund.pending()) return Decision.blocked(FinanceError.INVOICE_BLOCK_REFUND_PENDING);
        if (refund != null && refund.failed()) return Decision.blocked(FinanceError.INVOICE_BLOCK_REFUND_FAILED);
        if (pendingAfterSale) return Decision.blocked(FinanceError.INVOICE_BLOCK_AFTER_SALE);
        if (bill == null) {
            if (head.settlementMode() == OrderSettlementMode.CREDIT && receivable != null
                    && "CLOSED".equals(receivable.status()) && receivable.receivedAmount().signum() == 0
                    && receivable.adjustedAmount().compareTo(receivable.receivableAmount()) == 0
                    && CreditEvidence.matchesBill(head, receivable.clubCode(), receivable.receivableAmount(), BigDecimal.ZERO)) {
                return Decision.blocked(FinanceError.INVOICE_BLOCK_CREDIT_ADJUSTED);
            }
            return Decision.blocked(InvoiceBlockReason.unconfirmedError(head));
        }
        if (!LedgerPolicy.matchesAmount(bill, head) || !Objects.equals(head.clubCode(), bill.clubCode())) {
            return Decision.blocked(FinanceError.INVOICE_BLOCK_RECEIPT_MISMATCH);
        }
        // 账期退货已冲减应收。现金原核销不变，只扣除同一原支付已成功退回的金额。
        var returned = refund == null ? BigDecimal.ZERO : refund.refundedAmount();
        if (returned.signum() < 0 || returned.compareTo(bill.amount()) > 0) {
            return Decision.blocked(FinanceError.INVOICE_BLOCK_REFUND_FAILED);
        }
        if (head.settlementMode() == OrderSettlementMode.CASH) {
            if (entries.size() > 1) return Decision.blocked(FinanceError.INVOICE_BLOCK_CASH_MULTIPLE);
            boolean matched = returned.signum() > 0
                    ? LedgerPolicy.cashEvidence(bill, head, entries) && entries.getFirst().originalReceipt()
                    : LedgerPolicy.cashMatched(bill, head, entries);
            if (!matched || bill.receiptNo() == null || !"WECHAT".equals(bill.receiptChannel())
                    || !entries.getFirst().transactionNo().equals(bill.receiptTransactionNo())) {
                return Decision.blocked(FinanceError.INVOICE_BLOCK_CASH_MISMATCH);
            }
        } else {
            var reason = CreditEvidence.contractError(head, bill.dueDate(), signed);
            if (reason != null) return Decision.blocked(reason);
            if (head.paymentStage() != OrderPaymentStage.RELEASED) return Decision.blocked(FinanceError.INVOICE_BLOCK_CREDIT_UNRELEASED);
            if (!LedgerPolicy.creditPaymentMatches(head, bill, entries, returned.signum() > 0)) {
                return Decision.blocked(FinanceError.INVOICE_BLOCK_CREDIT_MISMATCH);
            }
        }
        var net = bill.amount().subtract(returned);
        return net.signum() == 0 ? Decision.blocked(FinanceError.INVOICE_BLOCK_FULL_REFUND) : new Decision(net, null);
    }

    List<InvoiceAllocation> recheck(InvoiceRow request) {
        var items = invoices.allocations(List.of(request.requestNo()));
        var heads = lock(items.stream().map(InvoiceAllocation::orderNo).toList(), null);
        // lock 已核对全部订单属于同一会员和主体，这里再与原申请比对，财务经办人无需是下单人。
        var first = heads.getFirst();
        if (!first.userNo().equals(request.userNo()) || !Objects.equals(first.clubCode(), request.clubCode())) {
            throw FinanceError.INVOICE_OWNER_MISMATCH.exception();
        }
        var available = available(heads, request.requestNo());
        Map<String, BigDecimal> amounts = items.stream().collect(Collectors.toMap(InvoiceAllocation::orderNo, InvoiceAllocation::amount));
        for (var head : heads) {
            var amount = amounts.get(head.orderNo());
            if (amount.signum() <= 0 || amount.compareTo(available.get(head.orderNo())) > 0) {
                throw FinanceError.INVOICE_BALANCE_CHANGED.exception();
            }
        }
        if (amounts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(request.totalAmount()) != 0) {
            throw FinanceError.INVOICE_ALLOCATION_MISMATCH.exception();
        }
        return items;
    }
}
