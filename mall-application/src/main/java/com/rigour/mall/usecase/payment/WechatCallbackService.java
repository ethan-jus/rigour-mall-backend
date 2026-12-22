package com.rigour.mall.usecase.payment;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.integration.wechatpay.WechatPayCallbackVerifier;
import com.rigour.mall.integration.wechatpay.WechatPayException;
import com.rigour.mall.integration.wechatpay.WechatPayProperties;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * 微信支付结果回调业务处理：验签解密后仅按商户单号定位本地支付流水，
 * 逐项复核商户号、AppID、金额与币种，成功走统一入账，关闭/失败仅转换待支付流水。
 * 证据不一致转人工核对并应答成功，避免重试风暴；仅未知基础设施异常向上抛出由微信重试。
 */
@Service
public class WechatCallbackService {
    private static final Logger LOG = LoggerFactory.getLogger(WechatCallbackService.class);
    private static final Pattern TXN_NO = Pattern.compile("ZF[1-9][0-9]{0,18}");
    private static final Pattern REFUND_NO = Pattern.compile("TK[1-9][0-9]{0,18}");
    private static final String ORIGINAL_TYPE_TRANSACTION = "transaction";
    private static final String ORIGINAL_TYPE_REFUND = "refund";

    private final WechatPayProperties properties;
    private final WechatPayCallbackVerifier verifier;
    private final PaymentTransactions payments;
    private final WechatPaymentSettlement settlement;
    private final TradeOrderAdministration writes;
    private final OrderReturns returns;
    private final RefundReconciliation refunds;
    private final TransactionTemplate tx;

    WechatCallbackService(WechatPayProperties properties, WechatPayCallbackVerifier verifier,
                          PaymentTransactions payments, WechatPaymentSettlement settlement,
                          TradeOrderAdministration writes, OrderReturns returns,
                          RefundReconciliation refunds, PlatformTransactionManager transactions) {
        this.properties = properties;
        this.verifier = verifier;
        this.payments = payments;
        this.settlement = settlement;
        this.writes = writes;
        this.returns = returns;
        this.refunds = refunds;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** 处理支付结果回调；鉴权/报文异常抛出渠道异常，业务异常落人工核对后正常返回。 */
    public void handlePayment(String timestamp, String nonce, String signature, String serial, byte[] body) {
        var message = verifier.verify(timestamp, nonce, signature, serial, body);
        if (!ORIGINAL_TYPE_TRANSACTION.equals(message.originalType())) {
            LOG.error("微信支付回调资源类型不是支付交易，originalType={}", message.originalType());
            throw WechatPayException.rejected("CALLBACK_BAD_REQUEST");
        }
        JsonNode resource = message.resource();
        String mchId = text(resource, "mchid");
        String appId = text(resource, "appid");
        if (!properties.mchId().equals(mchId) || !properties.appId().equals(appId)) {
            LOG.error("微信支付回调商户号或 AppID 与配置不一致");
            throw WechatPayException.rejected("CALLBACK_BAD_REQUEST");
        }
        String txnNo = text(resource, "out_trade_no");
        if (txnNo == null || !TXN_NO.matcher(txnNo).matches()) {
            LOG.error("微信支付回调商户单号格式无效");
            return;
        }
        var txn = payments.find(txnNo);
        if (txn == null) {
            LOG.error("微信支付回调未找到本地支付流水，流水号={}", txnNo);
            return;
        }
        if (!PaymentTransactions.CHANNEL_WECHAT.equals(txn.channel())) {
            LOG.error("微信支付回调命中非微信渠道流水，流水号={}", txnNo);
            return;
        }
        if (!amountMatches(txn, resource)) {
            LOG.error("微信支付回调金额或币种与本地流水不一致，转人工核对，订单号={}，流水号={}",
                    txn.orderNo(), txn.txnNo());
            settlement.flagForReconcile(txn.orderNo(), txn.txnNo());
            return;
        }
        String tradeState = text(resource, "trade_state");
        if ("SUCCESS".equals(tradeState)) {
            handleSuccess(txn, resource);
            return;
        }
        if ("CLOSED".equals(tradeState)) {
            transition(txn, true);
            return;
        }
        if ("PAYERROR".equals(tradeState)) {
            transition(txn, false);
            return;
        }
        LOG.warn("微信支付回调状态无需处理，流水号={}", txn.txnNo());
    }

    /** 处理退款结果回调；仅校验通过后触发该退款单一次核对，结果以查单与受保护转换入账。 */
    public void handleRefund(String timestamp, String nonce, String signature, String serial, byte[] body) {
        var message = verifier.verify(timestamp, nonce, signature, serial, body);
        if (!ORIGINAL_TYPE_REFUND.equals(message.originalType())) {
            LOG.error("微信支付回调资源类型不是退款，originalType={}", message.originalType());
            throw WechatPayException.rejected("CALLBACK_BAD_REQUEST");
        }
        JsonNode resource = message.resource();
        if (!properties.mchId().equals(text(resource, "mchid"))) {
            LOG.error("微信退款回调商户号与配置不一致");
            throw WechatPayException.rejected("CALLBACK_BAD_REQUEST");
        }
        String refundNo = text(resource, "out_refund_no");
        if (refundNo == null || !REFUND_NO.matcher(refundNo).matches()) {
            LOG.error("微信退款回调商户退款单号格式无效");
            return;
        }
        String orderNo = returns.findOrderNoByRefund(refundNo);
        if (orderNo == null) {
            LOG.error("微信退款回调未找到退款记录，退款单号={}", refundNo);
            return;
        }
        var entry = returns.entries(orderNo).stream()
                .filter(e -> refundNo.equals(e.refundNo())).findFirst().orElse(null);
        if (entry == null) {
            LOG.error("微信退款回调未找到退款调整记录，退款单号={}", refundNo);
            return;
        }
        if (!"SUCCESS".equals(text(resource, "refund_status"))) {
            LOG.warn("微信退款回调状态非成功，交由轮询处理，退款单号={}", refundNo);
            return;
        }
        String refundId = text(resource, "refund_id");
        if (refundId == null || !FinanceNumber.validExternalSerial(refundId)) {
            LOG.error("微信退款成功回调缺少有效退款单号，退款单号={}", refundNo);
            return;
        }
        String outTradeNo = text(resource, "out_trade_no");
        if (outTradeNo != null && !outTradeNo.equals(entry.paymentNo())) {
            LOG.error("微信退款回调原支付单号与记录不一致，退款单号={}", refundNo);
            return;
        }
        if (!refundAmountMatches(resource, orderNo, entry)) {
            LOG.error("微信退款回调金额或币种与退款记录不一致，退款单号={}", refundNo);
            return;
        }
        try {
            refunds.reconcileRefund(orderNo, refundNo);
        } catch (BizException conflict) {
            LOG.error("微信退款回调核对业务冲突，退款单号={}，原因={}", refundNo, conflict.getMessage());
        }
    }

    private boolean refundAmountMatches(JsonNode resource, String orderNo, OrderReturns.Entry entry) {
        JsonNode amount = resource.get("amount");
        if (amount == null || !amount.isObject()) {
            return false;
        }
        JsonNode refund = amount.get("refund");
        JsonNode total = amount.get("total");
        JsonNode currency = amount.get("currency");
        if (refund == null || !refund.isIntegralNumber() || !refund.canConvertToLong()
                || total == null || !total.isIntegralNumber() || !total.canConvertToLong()
                || currency == null || !currency.isString() || !"CNY".equals(currency.asString())) {
            return false;
        }
        var payment = returns.payments(orderNo).stream()
                .filter(p -> entry.paymentNo() != null && entry.paymentNo().equals(p.number()))
                .findFirst().orElse(null);
        if (payment == null) {
            return false;
        }
        return fenEquals(entry.amount(), refund.asLong()) && fenEquals(payment.amount(), total.asLong());
    }

    private static boolean fenEquals(java.math.BigDecimal yuan, long fen) {
        if (yuan == null) {
            return false;
        }
        try {
            return yuan.movePointRight(2).longValueExact() == fen;
        } catch (ArithmeticException invalid) {
            return false;
        }
    }

    private void handleSuccess(PaymentTransactions.Txn txn, JsonNode resource) {
        String channelTxnNo = text(resource, "transaction_id");
        LocalDateTime paidAt = successTime(text(resource, "success_time"));
        if (channelTxnNo == null || channelTxnNo.isBlank() || channelTxnNo.length() > 128
                || channelTxnNo.codePoints().anyMatch(c -> Character.isWhitespace(c)
                        || Character.isSpaceChar(c) || Character.isISOControl(c))) {
            LOG.error("微信支付成功回调缺少有效渠道交易号，转人工核对，订单号={}，流水号={}",
                    txn.orderNo(), txn.txnNo());
            settlement.flagForReconcile(txn.orderNo(), txn.txnNo());
            return;
        }
        if (paidAt == null) {
            LOG.error("微信支付成功回调缺少有效成功时间，转人工核对，订单号={}，流水号={}",
                    txn.orderNo(), txn.txnNo());
            settlement.flagForReconcile(txn.orderNo(), txn.txnNo());
            return;
        }
        settlement.confirmPaid(txn.orderNo(), txn.txnNo(), channelTxnNo, paidAt);
    }

    private void transition(PaymentTransactions.Txn txn, boolean close) {
        tx.executeWithoutResult(status -> {
            writes.lockOrder(txn.orderNo());
            int updated = close ? payments.close(txn.orderNo(), txn.txnNo())
                    : payments.fail(txn.orderNo(), txn.txnNo());
            if (updated != 1) {
                LOG.warn("微信支付回调状态转换未生效，订单号={}，流水号={}", txn.orderNo(), txn.txnNo());
            }
        });
    }

    private static boolean amountMatches(PaymentTransactions.Txn txn, JsonNode resource) {
        JsonNode amount = resource.get("amount");
        if (amount == null || !amount.isObject()) {
            return false;
        }
        JsonNode total = amount.get("total");
        JsonNode currency = amount.get("currency");
        if (total == null || !total.isIntegralNumber() || !total.canConvertToLong()
                || currency == null || !currency.isString()) {
            return false;
        }
        return WechatPaymentSettlement.matchesAmount(txn, total.asLong(), currency.asString());
    }

    private static LocalDateTime successTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value).atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()
                    .truncatedTo(ChronoUnit.MICROS);
        } catch (DateTimeException invalid) {
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.has(field) || !node.get(field).isString()) {
            return null;
        }
        return node.get(field).asString();
    }
}
