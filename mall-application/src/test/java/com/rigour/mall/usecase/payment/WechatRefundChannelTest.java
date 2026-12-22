package com.rigour.mall.usecase.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.integration.wechatpay.WechatPayClient;
import com.rigour.mall.integration.wechatpay.WechatPayException;
import com.rigour.mall.integration.wechatpay.WechatPayProperties;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation.Receipt;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation.State;
import com.rigour.mall.usecase.finance.returns.SalesReturns.Attempt;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class WechatRefundChannelTest {
    private static final LocalDateTime STARTED = LocalDateTime.of(2026, 12, 22, 3, 0);
    private static final LocalDateTime NOTIFIED = LocalDateTime.of(2026, 12, 22, 3, 5);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 22, 3, 10);
    private static final WechatPayProperties PROPS = new WechatPayProperties(true, "wx-app", "1900000109",
            "0123456789abcdef0123456789abcdef", "MERCHANT_SERIAL_1", "private", "public", "PUB_KEY_ID_TEST",
            "https://mall.example.com/api/callback/v1/wechatpay/payments",
            "https://mall.example.com/api/callback/v1/wechatpay/refunds", "https://api.mch.weixin.qq.com", 2, 5);

    private final OrderReturns returns = mock(OrderReturns.class);
    private final WechatPayClient client = mock(WechatPayClient.class);
    private final WechatRefundChannel channel = new WechatRefundChannel(PROPS, returns, client);
    private final Attempt attempt = new Attempt("DD1", "TK1", "ZF1", new BigDecimal("50.00"), 1);

    @Test
    void submitSendsOriginalAmountsAndReturnsProcessingWithDatabaseTime() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        when(client.refund(any())).thenReturn(new WechatPayClient.RefundSubmit("5000001", "PROCESSING", "4200001"));
        when(returns.receiptWindow("TK1", 1)).thenReturn(window(STARTED, null, NOW));

        Receipt receipt = channel.submit(attempt);

        assertThat(receipt.state()).isEqualTo(State.PROCESSING);
        assertThat(receipt.attempt()).isEqualTo(attempt);
        assertThat(receipt.reference()).isEqualTo("5000001");
        assertThat(receipt.occurredAt()).isEqualTo(instant(NOW));
        verify(client).refund(new WechatPayClient.RefundOrder("ZF1", "TK1", 5000, 12345));
    }

    @Test
    void submitRejectionNeverBecomesEvidenceOfAClosedOrAbnormalChannelRefund() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        when(client.queryRefund("TK1")).thenReturn(reply("NOT_EXIST", null, null));
        when(returns.receiptWindow("TK1", 1)).thenReturn(window(STARTED, null, NOW));
        for (String code : List.of("REFUND_CLOSED", " refund-closed ", "Refund_Abnormal")) {
            org.mockito.Mockito.doThrow(WechatPayException.rejected(code)).when(client).refund(any());
            var rejected = channel.submit(attempt);
            assertThat(rejected.state()).isEqualTo(State.FAILED);
            assertThat(rejected.reference()).isEqualTo(code.endsWith("Abnormal")
                    ? "WX_REJECTED_REFUND_ABNORMAL" : "WX_REJECTED_REFUND_CLOSED");
        }
    }

    @Test
    void submitRejectedQueriesFirstAndFailsOnlyWhenNeverAccepted() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        when(client.refund(any())).thenThrow(WechatPayException.rejected("NOT_ENOUGH"));
        when(client.queryRefund("TK1")).thenReturn(reply("NOT_EXIST", null, null));
        when(returns.receiptWindow("TK1", 1)).thenReturn(window(STARTED, null, NOW));

        Receipt receipt = channel.submit(attempt);

        assertThat(receipt.state()).isEqualTo(State.FAILED);
        assertThat(receipt.reference()).isEqualTo("WX_NOT_ENOUGH");
        assertThat(receipt.occurredAt()).isEqualTo(instant(NOW));
        verify(client).queryRefund("TK1");
    }

    @Test
    void submitRejectedButQueryShowsAcceptedReturnsQueryState() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        when(client.refund(any())).thenThrow(WechatPayException.rejected("SYSTEM_BUSY"));
        when(client.queryRefund("TK1")).thenReturn(reply("PROCESSING", "5000001", null));
        when(returns.receiptWindow("TK1", 1)).thenReturn(window(STARTED, null, NOW));

        Receipt receipt = channel.submit(attempt);

        assertThat(receipt.state()).isEqualTo(State.PROCESSING);
        assertThat(receipt.reference()).isEqualTo("5000001");
        assertThat(receipt.occurredAt()).isEqualTo(instant(NOW));
    }

    @Test
    void submitUnknownOrConfigErrorNeverConcludesFailure() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        when(client.refund(any())).thenThrow(WechatPayException.unknown("NETWORK_ERROR", "网络异常"));
        assertThat(channel.submit(attempt).state()).isEqualTo(State.UNKNOWN);
        verify(client, never()).queryRefund(anyString());

        org.mockito.Mockito.doThrow(WechatPayException.rejected("SIGN_ERROR")).when(client).refund(any());
        assertThat(channel.submit(attempt).state()).isEqualTo(State.UNKNOWN);
        verify(client, never()).queryRefund(anyString());
    }

    @Test
    void submitRequiresVerifiableOriginalPayment() {
        when(returns.payments("DD1")).thenReturn(List.of());
        assertThat(channel.submit(attempt).state()).isEqualTo(State.UNKNOWN);

        when(returns.payments("DD1")).thenReturn(List.of(payment("40.00")));
        assertThat(channel.submit(attempt).state()).isEqualTo(State.UNKNOWN);
        verifyNoInteractions(client);
    }

    @Test
    void querySuccessPrefersRecordedRefundedAtForReplayStability() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        when(client.queryRefund("TK1")).thenReturn(reply("SUCCESS", "5000001",
                Instant.parse("2026-12-22T03:05:00Z")));
        when(returns.receiptWindow("TK1", 1)).thenReturn(window(STARTED, null, NOW));
        when(returns.entries("DD1")).thenReturn(List.of(entry("SUCCEEDED", LocalDateTime.of(2026, 12, 22, 3, 4))));

        Receipt receipt = channel.query(attempt);

        assertThat(receipt.state()).isEqualTo(State.SUCCEEDED);
        assertThat(receipt.reference()).isEqualTo("5000001");
        assertThat(receipt.occurredAt()).isEqualTo(instant(LocalDateTime.of(2026, 12, 22, 3, 4)));
    }

    @Test
    void querySuccessClampsWechatTimeIntoRecordedWindow() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        when(client.queryRefund("TK1")).thenReturn(reply("SUCCESS", "5000001",
                Instant.parse("2026-12-22T02:50:00Z")));
        when(returns.receiptWindow("TK1", 1)).thenReturn(window(STARTED, NOTIFIED, NOW));
        when(returns.entries("DD1")).thenReturn(List.of());

        Receipt early = channel.query(attempt);
        assertThat(early.occurredAt()).isEqualTo(instant(NOTIFIED));

        when(client.queryRefund("TK1")).thenReturn(reply("SUCCESS", "5000001",
                Instant.parse("2026-12-22T03:30:00Z")));
        Receipt future = channel.query(attempt);
        assertThat(future.occurredAt()).isEqualTo(instant(NOW));
    }

    @Test
    void queryProcessingUsesRecordedNotifiedAtOrDatabaseNow() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        when(client.queryRefund("TK1")).thenReturn(reply("PROCESSING", "5000001", null));
        when(returns.receiptWindow("TK1", 1)).thenReturn(window(STARTED, NOTIFIED, NOW));
        Receipt recorded = channel.query(attempt);
        assertThat(recorded.state()).isEqualTo(State.PROCESSING);
        assertThat(recorded.reference()).isEqualTo("5000001");
        assertThat(recorded.occurredAt()).isEqualTo(instant(NOTIFIED));

        when(returns.receiptWindow("TK1", 1)).thenReturn(window(STARTED, null, NOW));
        Receipt fresh = channel.query(attempt);
        assertThat(fresh.occurredAt()).isEqualTo(instant(NOW));
    }

    @Test
    void queryClosedAndAbnormalMapToFailedWithSpecificCodes() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        when(returns.receiptWindow("TK1", 1)).thenReturn(window(STARTED, NOTIFIED, NOW));
        when(client.queryRefund("TK1")).thenReturn(reply("CLOSED", "5000001",
                Instant.parse("2026-12-22T03:06:00Z")));
        Receipt closed = channel.query(attempt);
        assertThat(closed.state()).isEqualTo(State.FAILED);
        assertThat(closed.reference()).isEqualTo("WXQ_REFUND_CLOSED");
        assertThat(closed.occurredAt()).isEqualTo(instant(NOTIFIED));

        when(client.queryRefund("TK1")).thenReturn(reply("ABNORMAL", "5000001", null));
        Receipt abnormal = channel.query(attempt);
        assertThat(abnormal.state()).isEqualTo(State.FAILED);
        assertThat(abnormal.reference()).isEqualTo("WX_REFUND_ABNORMAL");
        assertThat(abnormal.occurredAt()).isEqualTo(instant(NOTIFIED));
    }

    @Test
    void queryNotFoundOnlyForExplicitResourceNotExists() {
        when(client.queryRefund("TK1")).thenReturn(reply("NOT_EXIST", null, null));
        Receipt receipt = channel.query(attempt);
        assertThat(receipt.state()).isEqualTo(State.NOT_FOUND);
        assertThat(receipt.reference()).isNull();
        assertThat(receipt.occurredAt()).isNull();
        verifyNoInteractions(returns);
    }

    @Test
    void queryFailureOrMissingRefundIdOnSuccessIsUnknown() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        when(client.queryRefund("TK1")).thenThrow(WechatPayException.unknown("HTTP_500", "服务异常"));
        assertThat(channel.query(attempt).state()).isEqualTo(State.UNKNOWN);

        org.mockito.Mockito.doReturn(reply("SUCCESS", null,
                Instant.parse("2026-12-22T03:05:00Z"))).when(client).queryRefund("TK1");
        assertThat(channel.query(attempt).state()).isEqualTo(State.UNKNOWN);
        verify(client, org.mockito.Mockito.times(2)).queryRefund("TK1");
        verify(returns, never()).entries(anyString());
    }

    @Test
    void disabledChannelReturnsUnknownWithoutCallingWechat() {
        var disabled = new WechatRefundChannel(new WechatPayProperties(false, "wx-app", "1900000109",
                "0123456789abcdef0123456789abcdef", "MERCHANT_SERIAL_1", "private", "public", "PUB_KEY_ID_TEST",
                "https://mall.example.com/api/callback/v1/wechatpay/payments",
                "https://mall.example.com/api/callback/v1/wechatpay/refunds", "https://api.mch.weixin.qq.com", 2, 5),
                returns, client);
        assertThat(disabled.query(attempt).state()).isEqualTo(State.UNKNOWN);
        assertThat(disabled.submit(attempt).state()).isEqualTo(State.UNKNOWN);
        verifyNoInteractions(client, returns);
    }

    private static WechatPayClient.RefundStatus reply(String status, String refundId, Instant time) {
        var evidence = "NOT_EXIST".equals(status) ? null : new WechatPayClient.RefundOrder("ZF1", "TK1", 5000, 12345);
        return new WechatPayClient.RefundStatus(status, refundId, time, evidence, evidence == null ? null : "4200001");
    }

    @Test
    void missingOrDifferentOriginalTransactionCannotAdvanceTheRefund() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        var evidence = reply("SUCCESS", "5000001", instant(NOW)).evidence();
        for (String transaction : new String[]{null, "4200002"}) {
            when(client.refund(any())).thenReturn(new WechatPayClient.RefundSubmit("5000001", "PROCESSING", transaction));
            assertThat(channel.submit(attempt).state()).isEqualTo(State.UNKNOWN);
            when(client.queryRefund("TK1")).thenReturn(new WechatPayClient.RefundStatus("SUCCESS", "5000001",
                    instant(NOW), evidence, transaction));
            assertThat(channel.query(attempt).state()).isEqualTo(State.UNKNOWN);
        }
        verify(returns, never()).receiptWindow("TK1", 1);
    }

    @Test
    void rejectsUnrelatedOrUnverifiableChannelEvidenceBeforeAnyTransition() {
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45")));
        for (String status : List.of("SUCCESS", "PROCESSING", "ABNORMAL", "CLOSED")) {
            for (var evidence : List.of(
                    new WechatPayClient.RefundOrder("ZF2", "TK1", 5000, 12345),
                    new WechatPayClient.RefundOrder("ZF1", "TK2", 5000, 12345),
                    new WechatPayClient.RefundOrder("ZF1", "TK1", 5001, 12345),
                    new WechatPayClient.RefundOrder("ZF1", "TK1", 5000, 12344))) {
                when(client.queryRefund("TK1")).thenReturn(
                        new WechatPayClient.RefundStatus(status, "5000001", instant(NOW), evidence, "4200001"));
                assertThat(channel.query(attempt).state()).isEqualTo(State.UNKNOWN);
            }
        }
        var ok = reply("SUCCESS", "5000001", instant(NOW));
        when(client.queryRefund("TK1")).thenReturn(new WechatPayClient.RefundStatus("SUCCESS", "5000001",
                instant(NOW), ok.evidence(), "4200002"));
        assertThat(channel.query(attempt).state()).isEqualTo(State.UNKNOWN);
        when(client.queryRefund("TK1")).thenReturn(ok);
        when(returns.payments("DD1")).thenReturn(List.of(payment("123.45"), payment("123.45")));
        assertThat(channel.query(attempt).state()).isEqualTo(State.UNKNOWN);
        verify(returns, never()).receiptWindow("TK1", 1);
    }

    private static OrderReturns.Payment payment(String amount) {
        return new OrderReturns.Payment(11L, "ZF1", "4200001", 1, new BigDecimal(amount),
                LocalDateTime.of(2026, 12, 22, 2, 5));
    }

    private static OrderReturns.ReceiptWindow window(LocalDateTime started, LocalDateTime notified,
                                                     LocalDateTime now) {
        return new OrderReturns.ReceiptWindow(started, notified, now);
    }

    private static OrderReturns.Entry entry(String refundStatus, LocalDateTime refundedAt) {
        return new OrderReturns.Entry(21L, "DD1", "SH1", "YS1", "REFUND_CASH", new BigDecimal("50.00"), "COMPLETED",
                "TK1", "ZF1", "5000001", refundStatus, new BigDecimal("50.00"), refundedAt, 1, refundStatus,
                refundedAt, null);
    }

    private static Instant instant(LocalDateTime utc) {
        return utc.toInstant(ZoneOffset.UTC);
    }
}
