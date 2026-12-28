package com.rigour.mall.usecase.payment;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.finance.api.ledger.OrderReceivables;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.integration.wechatpay.WechatPayClient;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CreditWechatSettlement;
import com.rigour.mall.usecase.trade.OrderFulfillmentRelease;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 微信到账统一入账入口，供支付回调、预支付查单与超时关单渠道复用。
 * 事务 A 先锁订单再锁流水并落成功状态；事务 B 独立完成放行、逾期到账收口或已关单留痕，
 * 每次重放都会执行事务 B 以自愈未完成的收尾。
 */
@Service
public class WechatPaymentSettlement {
    private static final Logger LOG = LoggerFactory.getLogger(WechatPaymentSettlement.class);
    private static final Set<String> UNSETTLED = Set.of(PaymentTransactions.STATUS_PENDING,
            PaymentTransactions.STATUS_CLOSED, PaymentTransactions.STATUS_FAILED);

    private final TradeOrderAdministration writes;
    private final TradeOrderReads orders;
    private final PaymentTransactions payments;
    private final OrderFulfillmentRelease release;
    private final OrderReceivables receivables;
    private final CreditWechatSettlement credit;
    private final TransactionTemplate tx;

    WechatPaymentSettlement(TradeOrderAdministration writes, TradeOrderReads orders, PaymentTransactions payments,
                            OrderFulfillmentRelease release, OrderReceivables receivables,
                            CreditWechatSettlement credit, PlatformTransactionManager transactions) {
        this.credit = credit;
        this.writes = writes;
        this.orders = orders;
        this.payments = payments;
        this.release = release;
        this.receivables = receivables;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 渠道到账证据是否与本地流水金额、币种完全一致（流水金额单位元，渠道金额单位分）。 */
    public static boolean matchesAmount(PaymentTransactions.Txn txn, Long totalFen, String currency) {
        if (txn == null || txn.amount() == null || totalFen == null
                || !PaymentTransactions.CURRENCY_CNY.equals(currency)) {
            return false;
        }
        try {
            return txn.amount().movePointRight(2).longValueExact() == totalFen;
        } catch (ArithmeticException invalid) {
            return false;
        }
    }

    /** 查单成功证据与本地流水金额、币种一致。 */
    public static boolean matchesAmount(PaymentTransactions.Txn txn, WechatPayClient.PaymentStatus status) {
        return status != null
                && matchesAmount(txn, status.totalFen() == null ? null : status.totalFen().longValue(), status.currency());
    }

    /** 到账证据异常或金额不符时，在锁订单后把未成功流水转人工核对，绝不放行。 */
    public void flagForReconcile(String orderNo, String txnNo) {
        tx.executeWithoutResult(status -> {
            writes.lockOrder(orderNo);
            payments.markReconcile(orderNo, txnNo);
        });
    }

    /**
     * 确认渠道到账并完成订单收口。成功返回表示已入账、已留痕或已转人工核对；
     * 仅未知基础设施异常向上抛出，交由上游重试。
     */
    public void confirmPaid(String orderNo, String txnNo, String channelTxnNo, LocalDateTime paidAt) {
        if (orderNo == null || orderNo.isBlank() || txnNo == null || txnNo.isBlank()) {
            throw FinanceError.PAYMENT_TXN_NOT_FOUND.exception();
        }
        if (channelTxnNo == null || !FinanceNumber.validExternalSerial(channelTxnNo) || paidAt == null) {
            throw FinanceError.CASH_REFERENCE_REQUIRED.exception();
        }
        LocalDateTime paid = paidAt.truncatedTo(ChronoUnit.MICROS);
        boolean settle;
        try {
            settle = Boolean.TRUE.equals(tx.execute(status -> markSucceeded(orderNo, txnNo, channelTxnNo, paid)));
        } catch (DuplicateKeyException occupied) {
            // 并发到账使渠道交易号唯一键冲突：回滚后以新事务把本单未成功流水置人工核对并应答成功。
            tx.executeWithoutResult(status -> markOccupied(orderNo, txnNo, channelTxnNo));
            return;
        }
        if (!settle) {
            return;
        }
        try {
            tx.executeWithoutResult(status -> settleOrder(orderNo, txnNo, channelTxnNo, paid));
        } catch (BizException failure) {
            LOG.error("到账收尾失败转人工核对，订单号={}，流水号={}，原因={}", orderNo, txnNo, failure.getMessage());
            tx.executeWithoutResult(status -> {
                writes.lockOrder(orderNo);
                payments.reconcileSucceeded(orderNo, txnNo);
            });
        }
    }

    private boolean markSucceeded(String orderNo, String txnNo, String channelTxnNo, LocalDateTime paidAt) {
        writes.lockOrder(orderNo);
        var txn = payments.lock(orderNo, txnNo);
        if (txn == null) {
            throw FinanceError.PAYMENT_TXN_NOT_FOUND.exception();
        }
        var occupant = payments.findOccupant(PaymentTransactions.CHANNEL_WECHAT, channelTxnNo);
        if (occupant != null && !occupant.txnNo().equals(txnNo)) {
            if (UNSETTLED.contains(txn.status())) {
                payments.markReconcile(orderNo, txnNo);
            }
            LOG.error("渠道交易号已被其他支付流水占用，订单号={}，流水号={}，占用流水号={}",
                    orderNo, txnNo, occupant.txnNo());
            return false;
        }
        return switch (txn.status()) {
            case PaymentTransactions.STATUS_SUCCEEDED -> {
                if (channelTxnNo.equals(txn.channelTxnNo()) && paidAt.equals(txn.paidAt())) {
                    yield true;
                }
                LOG.error("支付流水已成功但到账凭据不一致，订单号={}，流水号={}", orderNo, txnNo);
                yield false;
            }
            case PaymentTransactions.STATUS_RECONCILE_NEEDED -> {
                LOG.warn("支付流水待人工核对，忽略本次到账通知，订单号={}，流水号={}", orderNo, txnNo);
                yield false;
            }
            case PaymentTransactions.STATUS_PENDING, PaymentTransactions.STATUS_CLOSED,
                 PaymentTransactions.STATUS_FAILED -> {
                if (payments.claim(txn.id(), orderNo, txnNo, channelTxnNo, paidAt) != 1) {
                    LOG.warn("支付流水状态已变化，未完成入账标记，订单号={}，流水号={}", orderNo, txnNo);
                    yield false;
                }
                yield true;
            }
            default -> {
                LOG.warn("支付流水状态不支持入账，订单号={}，流水号={}，状态={}", orderNo, txnNo, txn.status());
                yield false;
            }
        };
    }

    private void markOccupied(String orderNo, String txnNo, String channelTxnNo) {
        writes.lockOrder(orderNo);
        var txn = payments.lock(orderNo, txnNo);
        if (txn == null) {
            return;
        }
        var occupant = payments.findOccupant(PaymentTransactions.CHANNEL_WECHAT, channelTxnNo);
        if (occupant != null && !occupant.txnNo().equals(txnNo) && UNSETTLED.contains(txn.status())) {
            payments.markReconcile(orderNo, txnNo);
            LOG.error("渠道交易号已被其他支付流水占用，订单号={}，流水号={}，占用流水号={}",
                    orderNo, txnNo, occupant.txnNo());
        }
    }

    private void settleOrder(String orderNo, String txnNo, String channelTxnNo, LocalDateTime paidAt) {
        Long orderId = writes.lockOrder(orderNo);
        var expiry = payments.repaymentExpiry(txnNo);
        if (expiry != null) {
            var head = orderId == null ? null : orders.find(orderNo);
            if (head == null || head.settlementMode() != OrderSettlementMode.CREDIT || paidAt.isAfter(expiry)) {
                throw FinanceError.PAYMENT_TXN_STATE_CONFLICT.exception();
            }
            credit.settle(head, txnNo, channelTxnNo);
            return;
        }
        if (orderId == null) {
            // 已逻辑删除或不可见的已关单仍要通过已关单到账留痕，绝不放行。
            release.releaseCash(orderNo, channelTxnNo);
            return;
        }
        OrderHead order = orders.find(orderNo);
        if (order == null) {
            release.releaseCash(orderNo, channelTxnNo);
            return;
        }
        if (order.settlementMode() == OrderSettlementMode.CREDIT) {
            // 历史账期渠道流水继续由财务人工核对。
            return;
        }
        boolean pendingCash = order.settlementMode() == OrderSettlementMode.CASH
                && order.workflowStatus() == OrderWorkflowStatus.PENDING_PAY
                && order.paidAt() == null && order.completedAt() == null && order.closedAt() == null;
        if (pendingCash && order.payExpireAt() != null && paidAt.isAfter(order.payExpireAt())) {
            LOG.error("订单付款逾期后到账，关闭订单并转财务核对退款，订单号={}，流水号={}，到账时间={}，截止时间={}",
                    orderNo, txnNo, paidAt, order.payExpireAt());
            receivables.close(orderNo, order.clubCode(), order.payableAmount(), null);
            writes.closeLatePayment(orderNo, order.version(), order.pricingVersion(), order.payableAmount(),
                    order.payExpireAt(), channelTxnNo);
            release.releaseCash(orderNo, channelTxnNo);
            return;
        }
        release.releaseCash(orderNo, channelTxnNo);
    }
}
