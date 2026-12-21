package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.foundation.BizException;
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
            throw BizException.forbidden("缺少对应的财务账款权限");
        }
    }

    static LedgerBalance existing(LedgerBalance balance) {
        if (balance == null) {
            throw BizException.notFound("账款不存在或已失效");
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
        if (balance.status() == LedgerStatus.CLOSED) return "账款已关闭";
        if (balance.status() == LedgerStatus.PAID) return "账款已结清";
        if (order == null || !Objects.equals(balance.orderNo(), order.orderNo())) return "未匹配到销售订单";
        if (order.workflowStatus() == OrderWorkflowStatus.CANCELLED
                || order.workflowStatus() == OrderWorkflowStatus.CLOSED) return "订单已取消或关闭";
        if (order.settlementMode() != OrderSettlementMode.CREDIT) return "现金订单由系统自动核销";
        if (order.workflowStatus() == OrderWorkflowStatus.PENDING_SIGN) return "合同待签署，订单未放行";
        // 历史异常单可能仅填有 paid_at，不能用这个时间把待支付当作已放行。
        if (order.paymentStage() != OrderPaymentStage.RELEASED || order.workflowStatus() == OrderWorkflowStatus.PENDING_PAY) {
            return "账期订单尚未放行";
        }
        if (order.clubCode() == null || !Objects.equals(balance.clubCode(), order.clubCode())) {
            return "账款与订单所属俱乐部不匹配";
        }
        if (balance.paidAmount().signum() > 0 || balance.confirmedAt() != null) {
            return "已有收款记录，请核对收款历史";
        }
        if (balance.status() == LedgerStatus.PARTIAL_PAID) return "部分收款状态与已收金额不符，请核对收款历史";
        if (!open(balance) || !matchesAmount(balance, order)) return "请核对应收余额与订单金额";
        if (payments.size() > 1) return "存在多笔到账流水，请先核对";
        if (payments.isEmpty()) return null;
        LedgerTransaction payment = payments.getFirst();
        if (!payment.verified() || !order.orderNo().equals(payment.orderNo())
                || !FinanceNumber.validExternalSerial(payment.transactionNo())
                || payment.paidAt() == null || payment.checkedAt() == null
                || order.createdAt() == null || payment.paidAt().isBefore(order.createdAt())
                || payment.paidAt().isAfter(payment.checkedAt())) {
            return "支付流水异常，请核对到账及退款记录";
        }
        if (payment.amount().compareTo(balance.amount()) != 0) return "到账金额与应收余额不一致";
        if (payment.pricingVersion() == null || !payment.pricingVersion().equals(order.pricingVersion())) {
            return "到账流水与订单价格版本不一致";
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
        if (!released(balance, order) || !matchesAmount(balance, order) || order.settlementMode() != OrderSettlementMode.CASH
                || order.displayStatus() == null || order.createdAt() == null || order.paidAt() == null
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
                // 支付及放行均按同一次数据库查询的 UTC 时间核验，避免应用与数据库时钟偏差误拒即时回调。
                && payment.checkedAt() != null && !payment.paidAt().isAfter(payment.checkedAt())
                && !order.paidAt().isAfter(payment.checkedAt())
                && (order.payExpireAt() == null || !payment.paidAt().isAfter(order.payExpireAt()));
    }

    private static boolean released(LedgerBalance balance, OrderHead order) {
        return order != null && order.paymentStage() == OrderPaymentStage.RELEASED
                && order.workflowStatus() != OrderWorkflowStatus.CANCELLED && order.workflowStatus() != OrderWorkflowStatus.CLOSED
                && Objects.equals(balance.orderNo(), order.orderNo()) && Objects.equals(balance.clubCode(), order.clubCode());
    }
}
