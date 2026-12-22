package com.rigour.mall.usecase.payment;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.integration.wechatpay.WechatPayCallbackVerifier;
import com.rigour.mall.integration.wechatpay.WechatPayException;
import com.rigour.mall.integration.wechatpay.WechatPayProperties;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation;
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
    private final OrderReturns returns = mock(OrderReturns.class);
    private final RefundReconciliation refunds = mock(RefundReconciliation.class);
    private final WechatCallbackService service = new WechatCallbackService(PROPS, verifier, payments, settlement,
            writes, returns, refunds, noopTx());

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

    @Test
    void refundSuccessCallbackTriggersSingleReconcile() throws Exception {
        givenRefundResource(refund("SUCCESS", "5000001", 12345, 5000, "CNY"));
        when(returns.findOrderNoByRefund("TK1")).thenReturn("DD1");
        when(returns.entries("DD1")).thenReturn(java.util.List.of(refundEntry()));
        when(returns.payments("DD1")).thenReturn(java.util.List.of(refundPayment(new BigDecimal("123.45"))));

        service.handleRefund("ts", "nonce", "sig", "serial", BODY);

        verify(refunds).reconcileRefund("DD1", "TK1");
        verifyNoInteractions(payments, settlement, writes);
    }

    @Test
    void refundNoticeWithoutCurrencyUsesVerifiedPaymentAndOnlyTriggersQuery() throws Exception {
        givenRefundResource("""
                {"mchid":"1900000109","out_trade_no":"ZF1","transaction_id":"4200001",
                 "out_refund_no":"TK1","refund_id":"5000001","refund_status":"SUCCESS",
                 "success_time":"2026-12-22T11:00:00+08:00","user_received_account":"支付用户零钱",
                 "amount":{"total":12345,"refund":5000,"payer_total":12000,"payer_refund":4800}}
                """);
        when(returns.findOrderNoByRefund("TK1")).thenReturn("DD1");
        when(returns.entries("DD1")).thenReturn(java.util.List.of(refundEntry()));
        when(returns.payments("DD1")).thenReturn(java.util.List.of(refundPayment(new BigDecimal("123.45"))));

        service.handleRefund("ts", "nonce", "sig", "serial", BODY);

        verify(refunds).reconcileRefund("DD1", "TK1");
        verifyNoInteractions(payments, settlement, writes);
    }

    @Test
    void refundNoticeRequiresBothOriginalNumbersAndIntegerFenEvenWithoutCurrency() throws Exception {
        when(returns.findOrderNoByRefund("TK1")).thenReturn("DD1");
        when(returns.entries("DD1")).thenReturn(java.util.List.of(refundEntry()));
        when(returns.payments("DD1")).thenReturn(java.util.List.of(refundPayment(new BigDecimal("123.45"))));
        String valid = refund("SUCCESS", "5000001", 12345, 5000, "CNY");
        String standard = valid.replace(",\"currency\":\"CNY\"", "");
        for (String invalid : java.util.List.of(
                valid.replace("4200001", "4200999"),
                valid.replace("transaction_id", "missing"),
                valid.replace("out_trade_no", "missing"),
                standard.replace("4200001", "4200999"),
                standard.replace("transaction_id", "missing"),
                standard.replace("out_trade_no", "missing"),
                standard.replace("12345", "12345.0"),
                standard.replace("5000}", "5000.0}"),
                standard.replace("12345", "9223372036854775808"),
                standard.replace("12345", "12346"),
                standard.replace("5000}", "4999}"),
                valid.replace("\"CNY\"", "null"),
                valid.replace("\"CNY\"", "123"))) {
            givenRefundResource(invalid);
            service.handleRefund("ts", "nonce", "sig", "serial", BODY);
        }
        verifyNoInteractions(refunds);
    }

    @Test
    void refundNoticeCannotSupplyMissingOrAmbiguousLocalEvidence() throws Exception {
        givenRefundResource(refund("SUCCESS", "5000001", 12345, 5000, "CNY"));
        when(returns.findOrderNoByRefund("TK1")).thenReturn("DD1");
        when(returns.entries("DD1")).thenReturn(java.util.List.of(refundEntry()));
        var original = refundPayment(new BigDecimal("123.45"));
        var missingChannel = new OrderReturns.Payment(11L, "ZF1", null, 1, original.amount(), original.paidAt());
        when(returns.payments("DD1")).thenReturn(java.util.List.of())
                .thenReturn(java.util.List.of(missingChannel))
                .thenReturn(java.util.List.of(original, original));
        for (int i = 0; i < 3; i++) {
            service.handleRefund("ts", "nonce", "sig", "serial", BODY);
        }
        verifyNoInteractions(refunds);
    }

    @Test
    void refundCallbackSwallowsBusinessConflictButPropagatesInfrastructureFailure() throws Exception {
        givenRefundResource(refund("SUCCESS", "5000001", 12345, 5000, "CNY"));
        when(returns.findOrderNoByRefund("TK1")).thenReturn("DD1");
        when(returns.entries("DD1")).thenReturn(java.util.List.of(refundEntry()));
        when(returns.payments("DD1")).thenReturn(java.util.List.of(refundPayment(new BigDecimal("123.45"))));
        org.mockito.Mockito.doThrow(com.rigour.mall.finance.api.FinanceError.REFUND_STATE_CHANGED.exception())
                .when(refunds).reconcileRefund("DD1", "TK1");

        service.handleRefund("ts", "nonce", "sig", "serial", BODY);

        org.mockito.Mockito.doThrow(new IllegalStateException("db down"))
                .when(refunds).reconcileRefund("DD1", "TK1");
        assertThatThrownBy(() -> service.handleRefund("ts", "nonce", "sig", "serial", BODY))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refundCallbackRejectsMerchantMismatchAndWrongType() throws Exception {
        givenRefundResource(refund("SUCCESS", "5000001", 12345, 5000, "CNY")
                .replace("1900000109", "1900000199"));
        assertThatThrownBy(() -> service.handleRefund("ts", "nonce", "sig", "serial", BODY))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> org.assertj.core.api.Assertions.assertThat(
                        ((WechatPayException) error).upstreamCode()).isEqualTo("CALLBACK_BAD_REQUEST"));

        when(verifier.verify("ts", "nonce", "sig", "serial", BODY)).thenReturn(new WechatPayCallbackVerifier.Message(
                "TRANSACTION.SUCCESS", "encrypt-resource", "transaction", json.readTree("{}")));
        assertThatThrownBy(() -> service.handleRefund("ts", "nonce", "sig", "serial", BODY))
                .isInstanceOf(WechatPayException.class);
        verifyNoInteractions(returns, refunds);
    }

    @Test
    void refundCallbackIgnoresNonSuccessStateUnknownRecordAndAmountMismatch() throws Exception {
        givenRefundResource(refund("CLOSED", "5000001", 12345, 5000, "CNY"));
        when(returns.findOrderNoByRefund("TK1")).thenReturn("DD1");
        when(returns.entries("DD1")).thenReturn(java.util.List.of(refundEntry()));
        when(returns.payments("DD1")).thenReturn(java.util.List.of(refundPayment(new BigDecimal("123.45"))));
        service.handleRefund("ts", "nonce", "sig", "serial", BODY);
        verifyNoInteractions(refunds);

        givenRefundResource(refund("SUCCESS", "5000001", 12345, 5001, "CNY"));
        service.handleRefund("ts", "nonce", "sig", "serial", BODY);
        verifyNoInteractions(refunds);

        givenRefundResource(refund("SUCCESS", "5000001", 12346, 5000, "CNY"));
        service.handleRefund("ts", "nonce", "sig", "serial", BODY);
        verifyNoInteractions(refunds);

        givenRefundResource(refund("SUCCESS", "5000001", 12345, 5000, "USD"));
        service.handleRefund("ts", "nonce", "sig", "serial", BODY);
        verifyNoInteractions(refunds);

        givenRefundResource(refund("SUCCESS", "5000001", 12345, 5000, "CNY").replace("ZF1", "ZF9"));
        service.handleRefund("ts", "nonce", "sig", "serial", BODY);
        verifyNoInteractions(refunds);

        when(returns.findOrderNoByRefund("TK1")).thenReturn(null);
        givenRefundResource(refund("SUCCESS", "5000001", 12345, 5000, "CNY"));
        service.handleRefund("ts", "nonce", "sig", "serial", BODY);
        verifyNoInteractions(refunds);
    }

    private void givenRefundResource(String resource) throws Exception {
        when(verifier.verify("ts", "nonce", "sig", "serial", BODY)).thenReturn(
                new WechatPayCallbackVerifier.Message("REFUND.SUCCESS", "encrypt-resource", "refund",
                        json.readTree(resource)));
    }

    private static String refund(String status, String refundId, int totalFen, int refundFen, String currency) {
        return "{\"mchid\":\"1900000109\",\"out_trade_no\":\"ZF1\",\"transaction_id\":\"4200001\","
                + "\"out_refund_no\":\"TK1\",\"refund_id\":\"" + refundId + "\",\"refund_status\":\"" + status + "\","
                + "\"success_time\":\"2026-12-22T11:00:00+08:00\",\"amount\":{\"total\":" + totalFen
                + ",\"refund\":" + refundFen + ",\"currency\":\"" + currency + "\"}}";
    }

    private static OrderReturns.Entry refundEntry() {
        return new OrderReturns.Entry(21L, "DD1", "SH1", "YS1", "REFUND_CASH", new BigDecimal("50.00"), "PENDING",
                "TK1", "ZF1", null, "FAILED", new BigDecimal("50.00"), null, 1, "FAILED",
                LocalDateTime.of(2026, 12, 22, 3, 0), "WX_REFUND_CLOSED");
    }

    private static OrderReturns.Payment refundPayment(BigDecimal amount) {
        return new OrderReturns.Payment(11L, "ZF1", "4200001", 1, amount, LocalDateTime.of(2026, 12, 22, 2, 5));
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
