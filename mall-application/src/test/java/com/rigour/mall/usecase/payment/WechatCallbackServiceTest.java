package com.rigour.mall.usecase.payment;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.integration.wechatpay.WechatPayCallbackVerifier;
import com.rigour.mall.integration.wechatpay.WechatPayException;
import com.rigour.mall.integration.wechatpay.WechatPayProperties;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import tools.jackson.databind.ObjectMapper;

class WechatCallbackServiceTest {
    private static final byte[] BODY = {1, 2, 3};
    private static final WechatPayProperties PROPS = new WechatPayProperties(true, "wx-app", "1900000109",
            "0123456789abcdef0123456789abcdef", "MERCHANT_SERIAL_1", "private", "public", "PUB_KEY_ID_TEST",
            "https://mall.example.com/api/callback/v1/wechatpay/payments",
            "https://mall.example.com/api/callback/v1/wechatpay/refunds", "https://api.mch.weixin.qq.com", 2, 5);
    private final ObjectMapper json = new ObjectMapper();
    private final WechatPayCallbackVerifier verifier = mock(WechatPayCallbackVerifier.class);
    private final PaymentTransactions payments = mock(PaymentTransactions.class);
    private final WechatPaymentSettlement settlement = mock(WechatPaymentSettlement.class);
    private final TradeOrderAdministration writes = mock(TradeOrderAdministration.class);
    private final WechatCallbackService service =
            new WechatCallbackService(PROPS, verifier, payments, settlement, writes, noopTx());

    @Test
    void successCallbackSettlesWithUtcPaidTime() throws Exception {
        givenResource(payment("SUCCESS", "4200001", "2026-12-22T10:05:00+08:00", 12345, "CNY"));
        when(payments.find("ZF1")).thenReturn(txn("PENDING", "WECHAT"));

        service.handlePayment("ts", "nonce", "sig", "serial", BODY);

        verify(settlement).confirmPaid("DD1", "ZF1", "4200001", LocalDateTime.of(2026, 12, 22, 2, 5));
        verify(settlement, never()).flagForReconcile(any(), any());
    }

    @Test
    void amountOrCurrencyMismatchFlagsForReconcileWithoutSettling() throws Exception {
        givenResource(payment("SUCCESS", "4200001", "2026-12-22T10:05:00+08:00", 12346, "CNY"));
        when(payments.find("ZF1")).thenReturn(txn("PENDING", "WECHAT"));

        service.handlePayment("ts", "nonce", "sig", "serial", BODY);

        verify(settlement).flagForReconcile("DD1", "ZF1");
        verify(settlement, never()).confirmPaid(any(), any(), any(), any());

        givenResource(payment("SUCCESS", "4200001", "2026-12-22T10:05:00+08:00", 12345, "USD"));
        service.handlePayment("ts", "nonce", "sig", "serial", BODY);
        verify(settlement, org.mockito.Mockito.times(2)).flagForReconcile("DD1", "ZF1");
        verify(settlement, never()).confirmPaid(any(), any(), any(), any());
    }

    @Test
    void rejectsMerchantOrAppMismatchBeforeTouchingData() throws Exception {
        givenResource(payment("SUCCESS", "4200001", "2026-12-22T10:05:00+08:00", 12345, "CNY")
                .replace("1900000109", "1900000199"));
        assertThatThrownBy(() -> service.handlePayment("ts", "nonce", "sig", "serial", BODY))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> {
                    var failure = (WechatPayException) error;
                    org.assertj.core.api.Assertions.assertThat(failure.kind())
                            .isEqualTo(WechatPayException.Kind.REJECTED);
                    org.assertj.core.api.Assertions.assertThat(failure.upstreamCode())
                            .isEqualTo("CALLBACK_BAD_REQUEST");
                });

        givenResource(payment("SUCCESS", "4200001", "2026-12-22T10:05:00+08:00", 12345, "CNY")
                .replace("wx-app", "wx-other"));
        assertThatThrownBy(() -> service.handlePayment("ts", "nonce", "sig", "serial", BODY))
                .isInstanceOf(WechatPayException.class);
        verifyNoInteractions(payments, settlement, writes);
    }

    @Test
    void rejectsUnexpectedOriginalResourceType() throws Exception {
        when(verifier.verify("ts", "nonce", "sig", "serial", BODY)).thenReturn(new WechatPayCallbackVerifier.Message(
                "REFUND.SUCCESS", "encrypt-resource", "refund", json.readTree("{}")));
        assertThatThrownBy(() -> service.handlePayment("ts", "nonce", "sig", "serial", BODY))
                .isInstanceOf(WechatPayException.class);
        verifyNoInteractions(payments, settlement);
    }

    @Test
    void unknownOrNonWechatTxnIsAcknowledgedWithoutStateChange() throws Exception {
        givenResource(payment("SUCCESS", "4200001", "2026-12-22T10:05:00+08:00", 12345, "CNY"));
        when(payments.find("ZF1")).thenReturn(null);
        service.handlePayment("ts", "nonce", "sig", "serial", BODY);
        verifyNoInteractions(settlement, writes);

        when(payments.find("ZF1")).thenReturn(txn("PENDING", "ALIPAY"));
        service.handlePayment("ts", "nonce", "sig", "serial", BODY);
        verifyNoInteractions(settlement, writes);

        givenResource(payment("SUCCESS", "4200001", "2026-12-22T10:05:00+08:00", 12345, "CNY")
                .replace("ZF1", "BAD-NO"));
        service.handlePayment("ts", "nonce", "sig", "serial", BODY);
        verifyNoInteractions(settlement, writes);
    }

    @Test
    void closedNotificationOnlyClosesPendingTxnUnderOrderLock() throws Exception {
        givenResource(payment("CLOSED", null, null, 12345, "CNY").replace("SUCCESS", "CLOSED"));
        when(payments.find("ZF1")).thenReturn(txn("PENDING", "WECHAT"));
        when(payments.close("DD1", "ZF1")).thenReturn(1);

        service.handlePayment("ts", "nonce", "sig", "serial", BODY);

        var order = inOrder(writes, payments);
        order.verify(writes).lockOrder("DD1");
        order.verify(payments).close("DD1", "ZF1");
        verify(payments, never()).fail(any(), any());
        verifyNoInteractions(settlement);
    }

    @Test
    void payErrorNotificationMarksPendingTxnFailed() throws Exception {
        givenResource(payment("PAYERROR", null, null, 12345, "CNY").replace("SUCCESS", "PAYERROR"));
        when(payments.find("ZF1")).thenReturn(txn("PENDING", "WECHAT"));
        when(payments.fail("DD1", "ZF1")).thenReturn(1);

        service.handlePayment("ts", "nonce", "sig", "serial", BODY);

        var order = inOrder(writes, payments);
        order.verify(writes).lockOrder("DD1");
        order.verify(payments).fail("DD1", "ZF1");
        verify(payments, never()).close(any(), any());
        verifyNoInteractions(settlement);
    }

    @Test
    void successWithoutCompleteEvidenceFlagsForReconcile() throws Exception {
        givenResource(payment("SUCCESS", "4200001", null, 12345, "CNY").replace(",\"success_time\":null", ""));
        when(payments.find("ZF1")).thenReturn(txn("PENDING", "WECHAT"));

        service.handlePayment("ts", "nonce", "sig", "serial", BODY);

        verify(settlement).flagForReconcile("DD1", "ZF1");
        verify(settlement, never()).confirmPaid(any(), any(), any(), any());
    }

    @Test
    void unhandledTradeStateIsIgnored() throws Exception {
        givenResource(payment("NOTPAY", null, null, 12345, "CNY").replace("SUCCESS", "NOTPAY"));
        when(payments.find("ZF1")).thenReturn(txn("PENDING", "WECHAT"));
        service.handlePayment("ts", "nonce", "sig", "serial", BODY);
        verifyNoInteractions(settlement, writes);
        verify(payments, never()).close(any(), any());
    }

    private void givenResource(String resource) throws Exception {
        when(verifier.verify("ts", "nonce", "sig", "serial", BODY)).thenReturn(
                new WechatPayCallbackVerifier.Message("TRANSACTION.SUCCESS", "encrypt-resource", "transaction",
                        json.readTree(resource)));
    }

    private static String payment(String state, String channelTxnNo, String successTime, int totalFen, String currency) {
        StringBuilder value = new StringBuilder("{\"mchid\":\"1900000109\",\"appid\":\"wx-app\","
                + "\"out_trade_no\":\"ZF1\",\"trade_state\":\"" + state + "\",");
        if (channelTxnNo != null) {
            value.append("\"transaction_id\":\"").append(channelTxnNo).append("\",");
        }
        value.append("\"success_time\":");
        value.append(successTime == null ? "null" : "\"" + successTime + "\"");
        value.append(",\"amount\":{\"total\":").append(totalFen).append(",\"currency\":\"").append(currency)
                .append("\"}}");
        return value.toString();
    }

    private static PaymentTransactions.Txn txn(String status, String channel) {
        return new PaymentTransactions.Txn(11L, "ZF1", "DD1", channel, null, 1,
                new BigDecimal("123.45"), status, null, 1);
    }

    private static PlatformTransactionManager noopTx() {
        return new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {}

            @Override
            protected void doCommit(DefaultTransactionStatus status) {}

            @Override
            protected void doRollback(DefaultTransactionStatus status) {}
        };
    }
}
