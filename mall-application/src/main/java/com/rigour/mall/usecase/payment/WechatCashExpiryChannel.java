package com.rigour.mall.usecase.payment;

import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.integration.wechatpay.WechatPayClient;
import com.rigour.mall.integration.wechatpay.WechatPayException;
import com.rigour.mall.integration.wechatpay.WechatPayProperties;
import com.rigour.mall.trade.api.ExpiringCash;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.usecase.trade.CashOrderExpiry;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 微信支付渠道的超时关单确认：仅在本地流水已全部关闭/失败（或从未发起支付）时签发关单凭据。
 * 外部查单/关单均在数据库事务外完成；本地状态转换先锁订单再按 PENDING 条件更新，与回调并发互斥。
 */
@Component
@ConditionalOnProperty(prefix = "mall.wechat.pay", name = "enabled", havingValue = "true")
public class WechatCashExpiryChannel implements CashOrderExpiry.Channel {
    private static final Logger LOG = LoggerFactory.getLogger(WechatCashExpiryChannel.class);
    /** 未向微信发起过任何支付尝试时的本地凭据，模型层据此记录 NO_ATTEMPT。 */
    public static final String NO_ATTEMPT_REFERENCE = "LOCAL-NO-ATTEMPT";
    private static final Pattern REFERENCE = Pattern.compile("[a-zA-Z0-9._:-]{1,128}");

    private final WechatPayProperties properties;
    private final PaymentTransactions payments;
    private final WechatPayClient client;
    private final WechatPaymentSettlement settlement;
    private final TradeOrderAdministration writes;
    private final TransactionTemplate tx;

    public WechatCashExpiryChannel(WechatPayProperties properties, PaymentTransactions payments,
                                   WechatPayClient client, WechatPaymentSettlement settlement,
                                   TradeOrderAdministration writes, PlatformTransactionManager transactions) {
        this.properties = properties;
        this.payments = payments;
        this.client = client;
        this.settlement = settlement;
        this.writes = writes;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public CashOrderExpiry.Confirmation confirmClosedUnpaid(ExpiringCash candidate) {
        if (candidate == null || !properties.ready()) {
            return null;
        }
        String orderNo = candidate.orderNo();
        var txns = payments.all(orderNo);
        if (txns.stream().anyMatch(t -> PaymentTransactions.STATUS_SUCCEEDED.equals(t.status())
                || PaymentTransactions.STATUS_RECONCILE_NEEDED.equals(t.status()))) {
            return null;
        }
        var pending = txns.stream().filter(t -> PaymentTransactions.STATUS_PENDING.equals(t.status())).toList();
        for (var txn : pending) {
            if (orderNo == null || !orderNo.equals(txn.orderNo())
                    || !PaymentTransactions.CHANNEL_WECHAT.equals(txn.channel())
                    || txn.txnNo() == null || txn.txnNo().isBlank()
                    || txn.priceVersion() == null || txn.priceVersion() != candidate.pricingVersion()
                    || candidate.payableAmount() == null || txn.amount() == null
                    || candidate.payableAmount().compareTo(txn.amount()) != 0) {
                LOG.warn("超时订单待支付流水归属、版本或金额不符，保留原状态，订单号={}，流水号={}",
                        orderNo, txn.txnNo());
                return null;
            }
        }
        for (var txn : pending) {
            if (!resolvePending(txn)) {
                return null;
            }
        }
        String reference = reference(orderNo, txns);
        if (reference == null) {
            LOG.warn("超时订单关单凭据编号无效，保留原状态，订单号={}", orderNo);
            return null;
        }
        return new CashOrderExpiry.Confirmation(candidate, reference);
    }

    /** 返回 true 表示该流水已确认转为 CLOSED/FAILED，可继续收口订单。 */
    private boolean resolvePending(PaymentTransactions.Txn txn) {
        WechatPayClient.PaymentStatus status;
        try {
            status = client.query(txn.txnNo());
        } catch (WechatPayException error) {
            LOG.warn("微信支付超时查单失败，保留原状态，流水号={}，错误码={}", txn.txnNo(), error.upstreamCode());
            return false;
        }
        if (conflictingAmount(txn, status)) {
            return false;
        }
        return switch (status.tradeState()) {
            case "SUCCESS" -> {
                settle(txn, status);
                yield false;
            }
            case "CLOSED", "NOT_EXIST", "REVOKED" -> closeLocal(txn);
            case "PAYERROR" -> failLocal(txn);
            case "NOTPAY", "USERPAYING" -> closeThenRequery(txn);
            default -> {
                LOG.warn("微信支付超时查单返回未识别状态，保留原状态，流水号={}", txn.txnNo());
                yield false;
            }
        };
    }

    private boolean closeThenRequery(PaymentTransactions.Txn txn) {
        try {
            client.close(txn.txnNo());
        } catch (WechatPayException error) {
            boolean orderPaid = error.kind() == WechatPayException.Kind.REJECTED
                    && ("ORDERPAID".equals(error.upstreamCode()) || "ORDER_PAID".equals(error.upstreamCode()));
            if (!orderPaid) {
                LOG.warn("微信支付超时关单未确认，保留原状态，流水号={}，错误码={}", txn.txnNo(), error.upstreamCode());
                return false;
            }
        }
        WechatPayClient.PaymentStatus after;
        try {
            after = client.query(txn.txnNo());
        } catch (WechatPayException error) {
            LOG.warn("微信支付超时关单后查单失败，保留原状态，流水号={}，错误码={}", txn.txnNo(), error.upstreamCode());
            return false;
        }
        if (conflictingAmount(txn, after)) {
            return false;
        }
        return switch (after.tradeState()) {
            case "SUCCESS" -> {
                settle(txn, after);
                yield false;
            }
            case "CLOSED", "NOT_EXIST", "REVOKED" -> closeLocal(txn);
            default -> {
                LOG.warn("微信支付超时关单后仍为未终结状态，保留原状态，流水号={}", txn.txnNo());
                yield false;
            }
        };
    }

    /** 未支付时渠道可省略金额。若返回金额，首次查单和关单复查均须一致；成功仍按入账规则核验。 */
    private static boolean conflictingAmount(PaymentTransactions.Txn txn, WechatPayClient.PaymentStatus status) {
        if (!"SUCCESS".equals(status.tradeState()) && (status.totalFen() != null || status.currency() != null)
                && !WechatPaymentSettlement.matchesAmount(txn, status)) {
            LOG.warn("微信支付超时查单金额或币种不一致，保留原流水，订单号={}，流水号={}", txn.orderNo(), txn.txnNo());
            return true;
        }
        return false;
    }

    private void settle(PaymentTransactions.Txn txn, WechatPayClient.PaymentStatus status) {
        if (status.transactionId() == null || status.successTime() == null
                || !FinanceNumber.validExternalSerial(status.transactionId())
                || !WechatPaymentSettlement.matchesAmount(txn, status)) {
            LOG.error("微信支付超时查单成功但凭据不完整或金额不一致，转人工核对，订单号={}，流水号={}",
                    txn.orderNo(), txn.txnNo());
            settlement.flagForReconcile(txn.orderNo(), txn.txnNo());
            return;
        }
        LocalDateTime paidAt = LocalDateTime.ofInstant(status.successTime(), ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MICROS);
        settlement.confirmPaid(txn.orderNo(), txn.txnNo(), status.transactionId(), paidAt);
    }

    private boolean closeLocal(PaymentTransactions.Txn txn) {
        int updated = transition(txn, true);
        if (updated != 1) {
            LOG.info("微信支付超时关闭本地流水未生效，可能已并发变化，流水号={}", txn.txnNo());
        }
        return updated == 1;
    }

    private boolean failLocal(PaymentTransactions.Txn txn) {
        int updated = transition(txn, false);
        if (updated != 1) {
            LOG.info("微信支付超时置失败未生效，可能已并发变化，流水号={}", txn.txnNo());
        }
        return updated == 1;
    }

    private int transition(PaymentTransactions.Txn txn, boolean close) {
        Integer updated = tx.execute(status -> {
            writes.lockOrder(txn.orderNo());
            return close ? payments.close(txn.orderNo(), txn.txnNo())
                    : payments.fail(txn.orderNo(), txn.txnNo());
        });
        return updated == null ? 0 : updated;
    }

    private static String reference(String orderNo, List<PaymentTransactions.Txn> txns) {
        if (txns.isEmpty()) {
            return NO_ATTEMPT_REFERENCE;
        }
        String reference = "WXCLOSE:" + orderNo + ":" + txns.getLast().txnNo();
        return REFERENCE.matcher(reference).matches() ? reference : null;
    }
}
