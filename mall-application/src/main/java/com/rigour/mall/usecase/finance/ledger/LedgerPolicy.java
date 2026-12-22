package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** 页面按钮与写接口共用同一套账款权限和结清条件。 */
public final class LedgerPolicy {
    private LedgerPolicy() {}

    static boolean granted(Actor actor, String code) {
        return actor.access().permissions().get(code) == Scope.ALL;
    }

    static void require(Actor actor, String menu, String action) {
        if (!granted(actor, menu) || (action != null && !granted(actor, menu + "." + action))) {
            throw FinanceError.LEDGER_FORBIDDEN.exception();
        }
    }

    static LedgerBalance existing(LedgerBalance balance) {
        if (balance == null) {
            throw FinanceError.LEDGER_NOT_FOUND.exception();
        }
        return balance;
    }

    static BigDecimal unpaid(LedgerBalance row) {
        return row.amount().subtract(row.paidAmount());
    }

    static boolean open(LedgerBalance row) {
        return row.paymentConsistent() && (row.status() == LedgerStatus.OPEN || row.status() == LedgerStatus.PARTIAL_PAID)
                && row.paidAmount().signum() >= 0 && unpaid(row).signum() > 0;
    }

    static boolean supplementable(LedgerBalance row) {
        return row.paymentConsistent() && row.status() == LedgerStatus.PAID && row.lastPaymentNo() != null
                && row.paidAmount().signum() > 0 && unpaid(row).signum() == 0;
    }

    /** 仅放行的账期单可人工核销，财务一次确认全额，不允许部分到账。 */
    static boolean collectible(LedgerBalance balance, OrderHead order, List<LedgerTransaction> payments) {
        return collectionBlockReason(balance, order, payments) == null;
    }

    /** 列表、详情、上传凭证及收款提交共用判断，返回空值表示账款本身允许全额确认。 */
    static String collectionBlockReason(LedgerBalance balance, OrderHead order, List<LedgerTransaction> payments) {
        var error = collectionError(balance, order, payments);
        return error == null ? null : error.detail();
    }

    static FinanceError collectionError(LedgerBalance balance, OrderHead order, List<LedgerTransaction> payments) {
        if (balance.status() == LedgerStatus.CLOSED) return FinanceError.COLLECTION_CLOSED;
        if (balance.status() == LedgerStatus.PAID) return FinanceError.COLLECTION_PAID;
        if (order == null || !Objects.equals(balance.orderNo(), order.orderNo())) return FinanceError.COLLECTION_ORDER_MISSING;
        if (order.workflowStatus() == OrderWorkflowStatus.CANCELLED
                || order.workflowStatus() == OrderWorkflowStatus.CLOSED) return FinanceError.COLLECTION_ORDER_CLOSED;
        if (order.settlementMode() != OrderSettlementMode.CREDIT) return FinanceError.COLLECTION_CASH_AUTOMATIC;
        if (order.workflowStatus() == OrderWorkflowStatus.PENDING_SIGN) return FinanceError.COLLECTION_UNSIGNED;
        // 历史异常单可能仅填有 paid_at，不能用这个时间把待支付当作已放行。
        if (order.paymentStage() != OrderPaymentStage.RELEASED || order.workflowStatus() == OrderWorkflowStatus.PENDING_PAY) {
            return FinanceError.COLLECTION_CREDIT_PENDING;
        }
        if (order.clubCode() == null || !Objects.equals(balance.clubCode(), order.clubCode())) {
            return FinanceError.COLLECTION_CLUB_MISMATCH;
        }
        if (balance.paidAmount().signum() > 0 || balance.confirmedAt() != null) {
            return FinanceError.COLLECTION_RECEIPT_EXISTS;
        }
        if (balance.status() == LedgerStatus.PARTIAL_PAID) return FinanceError.COLLECTION_PARTIAL_MISMATCH;
        if (!open(balance) || !matchesAmount(balance, order)) return FinanceError.COLLECTION_BALANCE_MISMATCH;
        if (payments.size() > 1) return FinanceError.COLLECTION_MULTIPLE_PAYMENTS;
        if (payments.isEmpty()) return null;
        LedgerTransaction payment = payments.getFirst();
        if (!payment.verified() || !order.orderNo().equals(payment.orderNo())
                || !FinanceNumber.validExternalSerial(payment.transactionNo())
                || payment.paidAt() == null || payment.checkedAt() == null
                || order.createdAt() == null || payment.paidAt().isBefore(order.createdAt())
                || payment.paidAt().isAfter(payment.checkedAt())) {
            return FinanceError.COLLECTION_PAYMENT_INVALID;
        }
        if (payment.amount().compareTo(balance.amount()) != 0) return FinanceError.COLLECTION_PAYMENT_AMOUNT;
        if (payment.pricingVersion() == null || !payment.pricingVersion().equals(order.pricingVersion())) {
            return FinanceError.COLLECTION_PAYMENT_VERSION;
        }
        return null;
    }

    /** 原始应收必须等于成交金额，售后调减仅能影响净额。 */
    public static boolean matchesAmount(LedgerBalance balance, OrderHead order) {
        return matchesAmount(order, balance.originalAmount(), balance.amount());
    }

    static boolean matchesAmount(OrderHead order, BigDecimal original, BigDecimal net) {
        return original != null && order.payableAmount() != null && original.compareTo(order.payableAmount()) == 0
                && net != null && net.signum() >= 0 && net.compareTo(original) <= 0;
    }

    /** 复核已结清账期的收款归属和渠道。仅线下核销可缺少支付流水，原路退款时必须保留原交易。 */
    public static boolean creditPaymentMatches(OrderHead order, LedgerBalance bill, List<LedgerTransaction> entries,
                                               boolean refunded) {
        if (order.settlementMode() != OrderSettlementMode.CREDIT || !Objects.equals(order.orderNo(), bill.orderNo())
                || !Objects.equals(order.clubCode(), bill.clubCode()) || bill.receiptNo() == null
                || bill.status() != LedgerStatus.PAID || bill.amount().signum() <= 0
                || bill.paidAmount().compareTo(bill.amount()) != 0 || entries.size() > 1) return false;
        if (entries.isEmpty()) {
            return !refunded && ("BANK_TRANSFER".equals(bill.receiptChannel()) || "CASH".equals(bill.receiptChannel()));
        }
        var entry = entries.getFirst();
        return (refunded ? entry.originalReceipt() : entry.verified())
                && Objects.equals(bill.receiptChannel(), entry.channel()) && FinanceNumber.validExternalSerial(entry.transactionNo())
                && entry.transactionNo().equals(bill.receiptTransactionNo()) && order.orderNo().equals(entry.orderNo())
                && entry.amount().compareTo(bill.amount()) == 0 && entry.pricingVersion() != null
                && entry.pricingVersion().equals(order.pricingVersion()) && entry.paidAt() != null && entry.checkedAt() != null
                && order.createdAt() != null && !entry.paidAt().isBefore(order.createdAt()) && !entry.paidAt().isAfter(entry.checkedAt());
    }

    /** 现金单只认整单实付，锁定支付流水时已排除未成功、非人民币、处理中及已退款的支付。 */
    public static boolean cashMatched(LedgerBalance balance, OrderHead order, List<LedgerTransaction> payments) {
        return payments.size() == 1 && payments.getFirst().verified() && cashEvidence(balance, order, payments);
    }

    /** 已核销的原支付涉及退款时，用于复核原成交事实。退后开票另验原核销与退款结果，自动收款须使用 cashMatched。 */
    public static boolean cashEvidence(LedgerBalance balance, OrderHead order, List<LedgerTransaction> payments) {
        return released(balance, order) && order.displayStatus() != null && cashFacts(balance, order, payments);
    }

    /** 财务只读追溯。撤销后不再有放行状态，不能据原收款再次核销或开票。 */
    static boolean cancelledCashReceipt(LedgerBalance balance, OrderHead order, List<LedgerTransaction> payments) {
        if (order == null || order.workflowStatus() != OrderWorkflowStatus.CANCELLED
                || order.closedAt() == null || balance.status() != LedgerStatus.PAID
                || balance.receiptNo() == null || balance.receiptNo().isBlank()
                || !"WECHAT".equals(balance.receiptChannel())
                || !Objects.equals(balance.orderNo(), order.orderNo()) || !Objects.equals(balance.clubCode(), order.clubCode())
                || !cashFacts(balance, order, payments) || balance.amount().compareTo(balance.paidAmount()) != 0) {
            return false;
        }
        var payment = payments.getFirst();
        return (payment.originalReceipt() || payment.verified())
                && payment.paymentTxnNo() != null && !payment.paymentTxnNo().isBlank()
                && Objects.equals(balance.receiptTransactionNo(), payment.transactionNo())
                && !payment.paidAt().isAfter(order.closedAt()) && !order.paidAt().isAfter(order.closedAt())
                && !order.closedAt().isAfter(payment.checkedAt());
    }

    private static boolean cashFacts(LedgerBalance balance, OrderHead order, List<LedgerTransaction> payments) {
        if (!matchesAmount(balance, order) || order.settlementMode() != OrderSettlementMode.CASH
                || order.createdAt() == null || order.paidAt() == null
                || order.paidAt().isBefore(order.createdAt())
                || balance.amount().signum() <= 0 || balance.amount().compareTo(order.payableAmount()) != 0
                || payments.size() != 1) {
            return false;
        }
        var payment = payments.getFirst();
        return "WECHAT".equals(payment.channel()) && order.orderNo().equals(payment.orderNo())
                && FinanceNumber.validExternalSerial(payment.transactionNo())
                && payment.amount().compareTo(balance.amount()) == 0
                && payment.pricingVersion() != null && payment.pricingVersion().equals(order.pricingVersion())
                && payment.paidAt() != null && !payment.paidAt().isBefore(order.createdAt())
                && cashTimeVerified(balance, order, payment)
                && (order.payExpireAt() == null || !payment.paidAt().isAfter(order.payExpireAt()));
    }

    /** 首次核销严格使用查库时间。库时回拨时，只有同一笔已全额核销的原收款能证明到账曾被确认。 */
    private static boolean cashTimeVerified(LedgerBalance balance, OrderHead order, LedgerTransaction payment) {
        if (payment.checkedAt() == null) return false;
        if (!payment.paidAt().isAfter(payment.checkedAt()) && !order.paidAt().isAfter(payment.checkedAt())) {
            return true;
        }
        // confirmedAt 来自未冲回分摊的数据库登记时间，不能用渠道传入的到账时间作为自己的凭据。
        return balance.status() == LedgerStatus.PAID && balance.confirmedAt() != null
                && order.paymentStage() == OrderPaymentStage.RELEASED
                && balance.paidAmount() != null && balance.paidAmount().compareTo(balance.amount()) == 0
                && balance.receiptNo() != null && !balance.receiptNo().isBlank()
                && "WECHAT".equals(balance.receiptChannel())
                && payment.transactionNo().equals(balance.receiptTransactionNo())
                && payment.paymentTxnNo() != null && !payment.paymentTxnNo().isBlank()
                && payment.verified() && payment.paidAt().equals(order.paidAt())
                && !payment.paidAt().isAfter(balance.confirmedAt());
    }

    private static boolean released(LedgerBalance balance, OrderHead order) {
        return order != null && order.paymentStage() == OrderPaymentStage.RELEASED
                && order.workflowStatus() != OrderWorkflowStatus.CANCELLED && order.workflowStatus() != OrderWorkflowStatus.CLOSED
                && Objects.equals(balance.orderNo(), order.orderNo()) && Objects.equals(balance.clubCode(), order.clubCode());
    }
}
