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
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.usecase.finance.ledger.CreditEvidence;
import com.rigour.mall.usecase.finance.ledger.LedgerPolicy;
import java.math.BigDecimal;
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

    /** 仅认系统超时关闭的未付现金单。历史缺账、买家取消及关单后渠道回执不能据此补零。 */
    boolean confirmedUnpaidTimeout(OrderHead order) {
        return order.settlementMode() == OrderSettlementMode.CASH
                && order.workflowStatus() == OrderWorkflowStatus.CLOSED
                && "现金订单超时未支付".equals(order.cancelReason())
                && order.paidAt() == null && order.paymentStage() == null
                && order.closedAt() != null && order.payExpireAt() != null
                && !order.closedAt().isBefore(order.payExpireAt())
                && !confirmed.containsKey(order.orderNo())
                && payments.getOrDefault(order.orderNo(), List.of()).isEmpty()
                && !refunds.containsKey(order.id());
    }

    String describe(OrderHead order, String paymentStatus, OrderReceivableFact bill, Map<Long, OrderAgreementFact> agreements) {
        return assess(order, paymentStatus, bill, agreements).warning();
    }

    record Assessment(String warning, BigDecimal originalPayment) {}

    Assessment assess(OrderHead order, String paymentStatus, OrderReceivableFact bill, Map<Long, OrderAgreementFact> agreements) {
        var notes = new ArrayList<String>();
        boolean credit = order.settlementMode() == OrderSettlementMode.CREDIT;
        boolean paid = "PAID".equals(paymentStatus);
        var warning = CreditEvidence.warning(order, bill == null ? null : bill.dueDate(), agreements);
        if (warning != null) notes.add(warning);
        if (credit && bill != null && !CreditEvidence.matchesBill(order, bill.clubCode(), bill.receivableAmount(),
                bill.receivableAmount().subtract(bill.adjustedAmount()))) {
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
        var channel = payments.getOrDefault(order.orderNo(), List.of());
        // 微信账期应与原支付一致，线下银行转账和现金收款不强求微信流水。
        boolean matched = credit && receipt != null
                ? LedgerPolicy.matchesAmount(receipt, order)
                    && LedgerPolicy.creditPaymentMatches(order, receipt, channel, refunded || pending)
                : channel.size() == 1 && matches(order, bill, receipt, channel.getFirst(), refunded, pending);
        if (pending) notes.add("退款处理中");
        // 先冲减再收款的账期单以核销实收为准。无唯一原支付或核销不符时，不能用订单原价推断全退。
        boolean verifiedOriginal = paid && matched && channel.size() == 1 && (!credit || receipt != null && bill != null
                && receipt.accountNo().equals(bill.receivableNo()) && "PAID".equals(bill.status())
                && receipt.paidAmount().compareTo(bill.receivedAmount()) == 0
                && CreditEvidence.matchesBill(order, bill.clubCode(), bill.receivableAmount(), receipt.paidAmount()));
        boolean verifiedRefund = refunded && verifiedOriginal;
        if (verifiedRefund) {
            int comparison = refund.refundedAmount().compareTo(channel.getFirst().amount());
            notes.add(comparison < 0 ? "已部分退款" : comparison == 0 ? "已全额退款" : "退款金额超出实付");
        }
        if (refund != null && (refund.failed() || refunded && !verifiedRefund)) notes.add("退款渠道异常");
        if (channel.isEmpty()) {
            if (paid && (!credit || receipt != null && "WECHAT".equals(receipt.receiptChannel()))) {
                notes.add("缺少可核验的微信支付流水");
            } else if (paid && receipt != null && !matched) {
                notes.add("支付渠道流水异常");
            }
        } else if (!credit && !paid && order.paymentStage() == null
                && channel.stream().anyMatch(p -> p.verified() && p.paidAt() != null)) {
            notes.add("订单已关闭，渠道扣款待核对");
        } else if (!matched) {
            notes.add("支付渠道流水异常");
        } else if (!paid && !refunded && !pending) {
            notes.add("渠道已到账，尚未核销");
        }
        return new Assessment(notes.isEmpty() ? null : String.join("；", notes),
                verifiedOriginal ? channel.getFirst().amount() : null);
    }

    private static boolean matches(OrderHead order, OrderReceivableFact bill, LedgerBalance receipt,
                                   LedgerTransaction payment, boolean refunded, boolean pending) {
        boolean cash = order.settlementMode() == OrderSettlementMode.CASH;
        if (!order.orderNo().equals(payment.orderNo())) return false;
        if (receipt != null) {
            if (receipt.receiptNo() == null || !Objects.equals(payment.transactionNo(), receipt.receiptTransactionNo())
                    || !order.orderNo().equals(receipt.orderNo()) || !Objects.equals(order.clubCode(), receipt.clubCode())
                    || !LedgerPolicy.matchesAmount(receipt, order) || receipt.amount().signum() <= 0
                    || receipt.amount().compareTo(receipt.paidAmount()) != 0
                    || payment.amount().compareTo(receipt.paidAmount()) != 0) return false;
            // 已付撤销后原放行状态已结束。退款失败也只复核原支付，不用“能否再次核销”判断。
            boolean cancelledPaid = order.workflowStatus() == OrderWorkflowStatus.CANCELLED
                    && order.closedAt() != null && order.paidAt() != null;
            if (cash && !refunded && !pending && !cancelledPaid) return LedgerPolicy.cashMatched(receipt, order, List.of(payment));
        }
        var expected = cash || bill == null ? order.payableAmount() : bill.receivableAmount().subtract(bill.adjustedAmount());
        // 历史现金单可有原交易及有效退款回执但缺少核销。保留缺少收款提示，不把它当成已核销。
        boolean original = (refunded || pending) && payment.originalReceipt();
        boolean historical = cash && refunded && receipt == null;
        return (payment.verified() || original || historical) && (!cash || "WECHAT".equals(payment.channel()))
                && FinanceNumber.validExternalSerial(payment.transactionNo())
                && payment.amount().compareTo(expected) == 0
                && (historical || payment.pricingVersion() != null) && Objects.equals(payment.pricingVersion(), order.pricingVersion())
                && payment.paidAt() != null && order.createdAt() != null && !payment.paidAt().isBefore(order.createdAt())
                && payment.checkedAt() != null && !payment.paidAt().isAfter(payment.checkedAt())
                && (!cash || order.payExpireAt() == null || !payment.paidAt().isAfter(order.payExpireAt()));
    }
}
