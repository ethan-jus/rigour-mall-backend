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

/** 申请和出票共用同一资格检查，一份申请锁定一个订单，列表仍批量查询。 */
@Service
public class InvoiceEligibility {
    private final TradeOrderReads orders;
    private final TradeOrderAdministration writes;
    private final OrderAfterSaleReads afterSales;
    private final FinanceLedgers ledgers;
    private final FinanceInvoices invoices;
    private final CreditEvidence contracts;
    private final OrderFinanceReads finance;
    private final InvoiceReceipts receipts;

    InvoiceEligibility(TradeOrderReads orders, TradeOrderAdministration writes, OrderAfterSaleReads afterSales,
                       FinanceLedgers ledgers, FinanceInvoices invoices, CreditEvidence contracts, OrderFinanceReads finance,
                       InvoiceReceipts receipts) {
        this.receipts = receipts;
        this.finance = finance;
        this.contracts = contracts;
        this.orders = orders;
        this.writes = writes;
        this.afterSales = afterSales;
        this.ledgers = ledgers;
        this.invoices = invoices;
    }

    /** 请求仍兼容 orderNos 数组。幂等查询前先校验基数，重复传同一编号也不能算一笔。 */
    static String singleOrder(List<String> numbers) {
        if (numbers == null || numbers.isEmpty()) throw FinanceError.INVOICE_ORDER_REQUIRED.field("orderNos");
        if (numbers.size() != 1) throw FinanceError.INVOICE_SINGLE_ORDER_REQUIRED.field("orderNos");
        var no = numbers.getFirst();
        if (!validOrderNo(no)) throw FinanceError.INVOICE_ORDERS_INVALID.field("orderNos");
        return no;
    }

    static boolean validOrderNo(String no) {
        return no != null && no.matches("[A-Za-z0-9_-]{1,32}");
    }

    OrderHead lock(String no, String owner) {
        if (writes.lockOrder(no) == null) throw FinanceError.INVOICE_ORDER_UNAVAILABLE.exception();
        var heads = orders.heads(List.of(no));
        if (heads.size() != 1 || !no.equals(heads.getFirst().orderNo())) {
            throw FinanceError.INVOICE_ORDER_UNAVAILABLE.exception();
        }
        var head = heads.getFirst();
        if (owner != null && !owner.equals(head.userNo())) throw FinanceError.INVOICE_ORDER_UNAVAILABLE.exception();
        return head;
    }

    Map<String, BigDecimal> available(List<OrderHead> heads, String excluding) {
        var decisions = evaluateBatch(heads, excluding, true);
        Map<String, BigDecimal> result = new HashMap<>();
        for (var head : heads) {
            var available = decisions.get(head.orderNo()).decision();
            if (available.error() != null) throw available.error().exception();
            result.put(head.orderNo(), available.amount());
        }
        return result;
    }

    record Checked(Decision decision, InvoiceReceipts.Evidence evidence) {}

    /** 财务预览不排除全冲本身。退款、冲减、签收和最新占用仍按当前订单逐笔核对。 */
    Map<String, Decision> previewReopen(List<String> orderNos) {
        if (orderNos.isEmpty()) return Map.of();
        var heads = orders.heads(orderNos);
        if (heads.isEmpty()) return Map.of();
        var result = new HashMap<String, Decision>();
        evaluateBatch(heads, null, false).forEach((no, value) -> result.put(no, value.decision()));
        return result;
    }

    /** 小程序订单列表只返回本人当前可申请的订单号，代查订单不在此范围。 */
    public java.util.Set<String> applicableOrders(List<OrderHead> candidates) {
        return previewBatch(candidates).entrySet().stream()
                .filter(e -> e.getValue().decision().error() == null)
                .map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    /** 待申请列表按同一快照批量计算，展示结果不替代提交时的加锁复核。 */
    Map<String, Checked> previewBatch(List<OrderHead> heads) {
        var reversed = reversedOrders(heads.stream().map(OrderHead::orderNo).toList());
        var eligible = heads.stream().filter(h -> !reversed.contains(h.orderNo())).toList();
        var result = new HashMap<String, Checked>();
        if (!eligible.isEmpty()) result.putAll(evaluateBatch(eligible, null, false));
        reversed.forEach(no -> result.put(no, new Checked(Decision.blocked(FinanceError.INVOICE_REOPEN_BY_FINANCE), null)));
        return result;
    }

    public java.util.Set<String> reversedOrders(List<String> visibleOrderNos) {
        return new java.util.HashSet<>(invoices.reversedOrders(visibleOrderNos));
    }

    private Map<String, Checked> evaluateBatch(List<OrderHead> heads, String excluding, boolean lock) {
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
        return verifyReceipts(heads, result);
    }

    /** 财务及占用检查通过后才批查签收。缺凭据时先排除再分页，不能把不可申请的订单算进总数。 */
    private Map<String, Checked> verifyReceipts(List<OrderHead> heads, Map<String, Decision> decisions) {
        var eligible = heads.stream().filter(h -> decisions.get(h.orderNo()).error() == null).toList();
        var evidence = receipts.read(eligible);
        var result = new HashMap<String, Checked>();
        decisions.forEach((no, decision) -> {
            var proof = evidence.get(no);
            var checked = decision.error() == null && (proof == null || proof.missingGiftReceipt())
                    ? Decision.blocked(FinanceError.INVOICE_BLOCK_UNSIGNED) : decision;
            result.put(no, new Checked(checked, proof));
        });
        return result;
    }

    /** 订单明细未查到可展示票据时仍需核实申请占用。正式提交在锁定订单后批量复核。 */
    public Decision preview(OrderHead head, boolean pendingAfterSale, LedgerBalance bill,
                            List<LedgerTransaction> entries, Map<Long, OrderAgreementFact> signed,
                            OrderRefundSummary refund, OrderReceivableFact receivable) {
        var decision = evaluate(head, pendingAfterSale, bill, entries, signed, refund, receivable);
        if (decision.reason() != null) return decision;
        if (!reversedOrders(List.of(head.orderNo())).isEmpty()) {
            return Decision.blocked(FinanceError.INVOICE_REOPEN_BY_FINANCE);
        }
        var used = invoices.reserved(List.of(head.orderNo()), null).stream().findFirst().orElse(null);
        var remaining = subtractReserved(head, decision, used);
        return verifyReceipts(List.of(head), Map.of(head.orderNo(), remaining)).get(head.orderNo()).decision();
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
        // 已占用任何金额都不得再次申请，包括只占用部分金额的历史申请。
        // 财务登记时仅排除正在开具的申请自身，其余占用仍会拦截。
        return Decision.blocked(FinanceError.INVOICE_BLOCK_NO_BALANCE);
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
        var item = requireSingleLink(request, invoices.allocations(List.of(request.requestNo())));
        var head = lock(item.orderNo(), null);
        if (!head.userNo().equals(request.userNo()) || !Objects.equals(head.clubCode(), request.clubCode())) {
            throw FinanceError.INVOICE_OWNER_MISMATCH.exception();
        }
        var balance = available(List.of(head), request.requestNo()).get(item.orderNo());
        if (item.amount().signum() <= 0 || item.amount().compareTo(balance) > 0) {
            throw FinanceError.INVOICE_BALANCE_CHANGED.exception();
        }
        return List.of(item);
    }

    /** 不截取历史多关联首行。历史申请仍可按权限撤销，不得以编辑或换件掩盖关联异常。 */
    static InvoiceAllocation requireSingleLink(InvoiceRow row, List<InvoiceAllocation> items) {
        if (items == null || items.size() != 1 || items.getFirst() == null) {
            throw FinanceError.INVOICE_ORDER_LINK_INVALID.exception();
        }
        var item = items.getFirst();
        if (!row.requestNo().equals(item.requestNo()) || !validOrderNo(item.orderNo())) {
            throw FinanceError.INVOICE_ORDER_LINK_INVALID.exception();
        }
        if (item.amount() == null || item.amount().compareTo(row.totalAmount()) != 0) {
            throw FinanceError.INVOICE_ALLOCATION_MISMATCH.exception();
        }
        return item;
    }
}
