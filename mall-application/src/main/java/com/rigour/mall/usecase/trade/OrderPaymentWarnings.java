package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.OrderAgreementFact;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.finance.api.OrderRefundSummary;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.usecase.finance.ledger.CreditEvidence;
import com.rigour.mall.usecase.finance.ledger.LedgerPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** 仅为授权订单补充可核对的提示，不覆盖原交易状态，不影响筛选和收款权限。 */
record OrderPaymentWarnings(Map<Long, OrderRefundSummary> refunds, Map<String, List<LedgerTransaction>> payments,
                            Map<String, LedgerBalance> confirmed) {
    static OrderPaymentWarnings onPage(OrderFinanceReads finance, FinanceLedgers ledgers, Map<Long, String> orders) {
        if (orders.isEmpty()) return new OrderPaymentWarnings(Map.of(), Map.of(), Map.of());
        var numbers = List.copyOf(orders.values());
        var refunds = finance.refundsOnPage(orders).stream()
                .collect(Collectors.toMap(OrderRefundSummary::orderId, row -> row));
        var payments = ledgers.collectionTransactions(numbers, false).stream()
                .collect(Collectors.groupingBy(LedgerTransaction::orderNo));
        return new OrderPaymentWarnings(refunds, payments, ledgers.confirmedByOrders(numbers));
    }

    String describe(OrderHead order, String paymentStatus, OrderReceivableFact bill, Map<Long, OrderAgreementFact> agreements) {
        var notes = new ArrayList<String>();
        boolean credit = order.settlementMode() == OrderSettlementMode.CREDIT;
        boolean paid = "PAID".equals(paymentStatus);
        var warning = CreditEvidence.warning(order, bill == null ? null : bill.dueDate(), agreements);
        if (warning != null) notes.add(warning);
        if (credit && bill != null && (!Objects.equals(order.clubCode(), bill.clubCode())
                || bill.receivableAmount().compareTo(order.payableAmount()) != 0
                || bill.adjustedAmount().signum() < 0 || bill.adjustedAmount().compareTo(bill.receivableAmount()) > 0)) {
            notes.add("应收记录与原订单不一致");
        }
        // 全额冲减应收的账期单无需现金收款。其他已付单均需可追溯的足额核销记录。
        var receipt = confirmed.get(order.orderNo());
        if (paid && receipt == null
                && !(credit && bill != null && bill.receivedAmount().signum() == 0
                && bill.adjustedAmount().compareTo(bill.receivableAmount()) == 0)) {
            notes.add("缺少有效收款记录");
        }
        var refund = refunds.get(order.id());
        boolean refunded = refund != null && refund.refundedAmount().signum() > 0;
        boolean pending = refund != null && refund.pending();
        if (pending) notes.add("退款处理中");
        if (refunded) {
            int comparison = refund.refundedAmount().compareTo(order.payableAmount());
            notes.add(comparison < 0 ? "已部分退款" : comparison == 0 ? "已全额退款" : "退款金额超出实付");
        }
        if (refund != null && refund.failed()) notes.add("退款渠道异常");
        var channel = payments.getOrDefault(order.orderNo(), List.of());
        if (channel.isEmpty()) {
            if (!credit && paid) notes.add("缺少可核验的微信支付流水");
        } else if (channel.size() != 1 || !matches(order, bill, receipt, channel.getFirst(), refunded || pending)) {
            notes.add("支付渠道流水异常");
        } else if (!paid && !refunded && !pending) {
            notes.add("渠道已到账，尚未核销");
        }
        return notes.isEmpty() ? null : String.join("；", notes);
    }

    private static boolean matches(OrderHead order, OrderReceivableFact bill, LedgerBalance receipt,
                                   LedgerTransaction payment, boolean refunding) {
        boolean cash = order.settlementMode() == OrderSettlementMode.CASH;
        if (receipt != null) {
            if (receipt.receiptNo() == null || !Objects.equals(payment.transactionNo(), receipt.receiptTransactionNo())) {
                return false;
            }
            if (cash && !refunding) return LedgerPolicy.cashMatched(receipt, order, List.of(payment));
        }
        var expected = cash || bill == null ? order.payableAmount() : bill.receivableAmount().subtract(bill.adjustedAmount());
        // 渠道核销查询会排除退款中的交易，不据此将正常退款再标记为渠道异常。
        return (refunding || payment.verified()) && (!cash || "WECHAT".equals(payment.channel()))
                && FinanceNumber.validExternalSerial(payment.transactionNo())
                && payment.amount().compareTo(expected) == 0
                && payment.pricingVersion() != null && payment.pricingVersion().equals(order.pricingVersion())
                && payment.paidAt() != null && order.createdAt() != null && !payment.paidAt().isBefore(order.createdAt())
                && payment.checkedAt() != null && !payment.paidAt().isAfter(payment.checkedAt())
                && (!cash || order.payExpireAt() == null || !payment.paidAt().isAfter(order.payExpireAt()));
    }
}
