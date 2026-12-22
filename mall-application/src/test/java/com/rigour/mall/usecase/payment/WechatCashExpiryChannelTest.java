package com.rigour.mall.usecase.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.integration.wechatpay.WechatPayClient;
import com.rigour.mall.integration.wechatpay.WechatPayException;
import com.rigour.mall.integration.wechatpay.WechatPayProperties;
import com.rigour.mall.trade.api.ExpiringCash;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

class WechatCashExpiryChannelTest {
    private static final LocalDateTime DEADLINE = LocalDateTime.of(2026, 12, 22, 2, 30);
    private static final WechatPayProperties PROPS = new WechatPayProperties(true, "wx-app", "1900000109",
            "0123456789abcdef0123456789abcdef", "MERCHANT_SERIAL_1", "private", "public", "PUB_KEY_ID_TEST",
            "https://mall.example.com/api/callback/v1/wechatpay/payments",
            "https://mall.example.com/api/callback/v1/wechatpay/refunds", "https://api.mch.weixin.qq.com", 2, 5);

    private final PaymentTransactions payments = mock(PaymentTransactions.class);
    private final WechatPayClient client = mock(WechatPayClient.class);
    private final WechatPaymentSettlement settlement = mock(WechatPaymentSettlement.class);
    private final TradeOrderAdministration writes = mock(TradeOrderAdministration.class);
    private final WechatCashExpiryChannel channel =
            new WechatCashExpiryChannel(PROPS, payments, client, settlement, writes, noopTx());
    private final ExpiringCash candidate = new ExpiringCash(1L, "DD1", 3L, 1,
            new BigDecimal("123.45"), DEADLINE);

    @Test
    void noPaymentAttemptReturnsLocalNoAttemptReference() {
        when(payments.all("DD1")).thenReturn(List.of());

        var confirmation = channel.confirmClosedUnpaid(candidate);

        assertThat(confirmation).isEqualTo(
                new com.rigour.mall.usecase.trade.CashOrderExpiry.Confirmation(candidate, "LOCAL-NO-ATTEMPT"));
        verifyNoInteractions(client, writes, settlement);
    }

    @Test
    void existingClosedAttemptsReturnChannelCloseReference() {
        when(payments.all("DD1")).thenReturn(List.of(txn("CLOSED", 1)));

        var confirmation = channel.confirmClosedUnpaid(candidate);

        assertThat(confirmation.reference()).isEqualTo("WXCLOSE:DD1:ZF1");
        assertThat(confirmation.order()).isEqualTo(candidate);
        verifyNoInteractions(client, writes, settlement);
    }

    @Test
    void succeededOrReconcileTxnBlocksClosing() {
        for (String status : List.of("SUCCEEDED", "RECONCILE_NEEDED")) {
            when(payments.all("DD1")).thenReturn(List.of(txn(status, 1)));
            assertThat(channel.confirmClosedUnpaid(candidate)).isNull();
        }
        verifyNoInteractions(client, writes, settlement);
    }

    @Test
    void pendingTxnWithDifferentPriceVersionBlocksClosing() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 2)));
        assertThat(channel.confirmClosedUnpaid(candidate)).isNull();
        verifyNoInteractions(client, writes, settlement);
    }

    @Test
    void allPendingAttemptsMustMatchTheCandidateBeforeAnyChannelCall() {
        var valid = txn("PENDING", 1);
        when(client.query("ZF1")).thenReturn(status("CLOSED", null, null, null, null));
        for (var invalid : List.of(
                pending("ZF2", "DD2", "WECHAT", candidate.payableAmount()),
                pending("ZF2", "DD1", "CASH", candidate.payableAmount()),
                pending("ZF2", "DD1", "WECHAT", new BigDecimal("123.44")),
                pending("ZF2", "DD1", "WECHAT", null),
                pending(" ", "DD1", "WECHAT", candidate.payableAmount()))) {
            when(payments.all("DD1")).thenReturn(List.of(valid, invalid));
            assertThat(channel.confirmClosedUnpaid(candidate)).isNull();
        }
        verifyNoInteractions(client, writes, settlement);
        verify(payments, never()).close(any(), any());
        verify(payments, never()).fail(any(), any());
    }

    @Test
    void conflictingUnpaidEvidenceNeverClosesOrFailsPayment() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        for (var evidence : List.of(
                status("NOTPAY", null, null, 12344, "CNY"),
                status("USERPAYING", null, null, 12345, "USD"),
                status("CLOSED", null, null, 12346, "CNY"),
                status("PAYERROR", null, null, 12345, null),
                status("REVOKED", null, null, null, "CNY"))) {
            when(client.query("ZF1")).thenReturn(evidence);
            assertThat(channel.confirmClosedUnpaid(candidate)).isNull();
        }
        verify(client, never()).close(any());
        verify(payments, never()).close(any(), any());
        verify(payments, never()).fail(any(), any());
        verifyNoInteractions(writes, settlement);
    }

    @Test
    void conflictingEvidenceAfterUpstreamCloseLeavesLocalPaymentPending() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        when(client.query("ZF1")).thenReturn(status("NOTPAY", null, null, 12345, "CNY"),
                status("CLOSED", null, null, 12346, "CNY"));

        assertThat(channel.confirmClosedUnpaid(candidate)).isNull();

        verify(client).close("ZF1");
        verify(payments, never()).close(any(), any());
        verify(payments, never()).fail(any(), any());
        verifyNoInteractions(writes, settlement);
    }

    @Test
    void previouslyClosedVersionDoesNotBlockMatchingCurrentAttempt() {
        var newer = new ExpiringCash(1L, "DD1", 4L, 2, new BigDecimal("120.0"), DEADLINE);
        var current = new PaymentTransactions.Txn(12L, "ZF2", "DD1", "WECHAT", null, 2,
                new BigDecimal("120.00"), "PENDING", null, 1);
        when(payments.all("DD1")).thenReturn(List.of(txn("CLOSED", 1), current));
        when(client.query("ZF2")).thenReturn(status("CLOSED", null, null, 12000, "CNY"));
        when(payments.close("DD1", "ZF2")).thenReturn(1);

        assertThat(channel.confirmClosedUnpaid(newer).reference()).isEqualTo("WXCLOSE:DD1:ZF2");
        verify(client, never()).query("ZF1");
    }

    private static PaymentTransactions.Txn pending(String txnNo, String orderNo, String channel, BigDecimal amount) {
        return new PaymentTransactions.Txn(12L, txnNo, orderNo, channel, null, 1, amount, "PENDING", null, 1);
    }

    @Test
    void pendingQueryClosedClosesLocalTxnAndConfirms() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        when(client.query("ZF1")).thenReturn(status("CLOSED", null, null, null, null));
        when(payments.close("DD1", "ZF1")).thenReturn(1);

        var confirmation = channel.confirmClosedUnpaid(candidate);

        assertThat(confirmation.reference()).isEqualTo("WXCLOSE:DD1:ZF1");
        var order = inOrder(writes, payments);
        order.verify(writes).lockOrder("DD1");
        order.verify(payments).close("DD1", "ZF1");
        verify(payments, never()).fail(any(), any());
        verifyNoInteractions(settlement);
    }

    @Test
    void pendingQuerySuccessSettlesThroughUnifiedEntry() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        when(client.query("ZF1")).thenReturn(status("SUCCESS", "4200001",
                Instant.parse("2026-12-22T02:05:00Z"), 12345, "CNY"));

        var confirmation = channel.confirmClosedUnpaid(candidate);

        assertThat(confirmation).isNull();
        verify(settlement).confirmPaid("DD1", "ZF1", "4200001", LocalDateTime.of(2026, 12, 22, 2, 5));
        verify(payments, never()).close(any(), any());
        verify(payments, never()).fail(any(), any());
    }

    @Test
    void pendingQuerySuccessWithAmountMismatchFlagsForReconcile() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        when(client.query("ZF1")).thenReturn(status("SUCCESS", "4200001",
                Instant.parse("2026-12-22T02:05:00Z"), 12346, "CNY"));

        var confirmation = channel.confirmClosedUnpaid(candidate);

        assertThat(confirmation).isNull();
        verify(settlement).flagForReconcile("DD1", "ZF1");
        verify(settlement, never()).confirmPaid(any(), any(), any(), any());
        verify(payments, never()).close(any(), any());
    }

    @Test
    void pendingQueryPayErrorFailsLocalTxnAndConfirms() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        when(client.query("ZF1")).thenReturn(status("PAYERROR", null, null, null, null));
        when(payments.fail("DD1", "ZF1")).thenReturn(1);

        var confirmation = channel.confirmClosedUnpaid(candidate);

        assertThat(confirmation.reference()).isEqualTo("WXCLOSE:DD1:ZF1");
        var order = inOrder(writes, payments);
        order.verify(writes).lockOrder("DD1");
        order.verify(payments).fail("DD1", "ZF1");
        verifyNoInteractions(settlement);
    }

    @Test
    void notPayClosesUpstreamThenRequeryClosedClosesLocalTxn() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        when(client.query("ZF1")).thenReturn(status("NOTPAY", null, null, null, null),
                status("CLOSED", null, null, null, null));
        when(payments.close("DD1", "ZF1")).thenReturn(1);

        var confirmation = channel.confirmClosedUnpaid(candidate);

        assertThat(confirmation.reference()).isEqualTo("WXCLOSE:DD1:ZF1");
        verify(client).close("ZF1");
        var order = inOrder(client, writes, payments);
        order.verify(client).query("ZF1");
        order.verify(client).close("ZF1");
        order.verify(client).query("ZF1");
        order.verify(writes).lockOrder("DD1");
        order.verify(payments).close("DD1", "ZF1");
    }

    @Test
    void userPayingClosesUpstreamAndRequerySuccessSettles() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        when(client.query("ZF1")).thenReturn(status("USERPAYING", null, null, null, null),
                status("SUCCESS", "4200001", Instant.parse("2026-12-22T02:05:00Z"), 12345, "CNY"));

        var confirmation = channel.confirmClosedUnpaid(candidate);

        assertThat(confirmation).isNull();
        verify(client).close("ZF1");
        verify(settlement).confirmPaid("DD1", "ZF1", "4200001", LocalDateTime.of(2026, 12, 22, 2, 5));
        verify(payments, never()).close(any(), any());
    }

    @Test
    void closeRejectedOrderPaidRequerysAndSettles() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        when(client.query("ZF1")).thenReturn(status("USERPAYING", null, null, null, null),
                status("SUCCESS", "4200001", Instant.parse("2026-12-22T02:05:00Z"), 12345, "CNY"));
        org.mockito.Mockito.doThrow(WechatPayException.rejected("ORDERPAID")).when(client).close("ZF1");

        var confirmation = channel.confirmClosedUnpaid(candidate);

        assertThat(confirmation).isNull();
        verify(settlement).confirmPaid("DD1", "ZF1", "4200001", LocalDateTime.of(2026, 12, 22, 2, 5));
    }

    @Test
    void closeFailureOrQueryFailureKeepsOrderOpen() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        when(client.query("ZF1")).thenReturn(status("NOTPAY", null, null, null, null));
        org.mockito.Mockito.doThrow(WechatPayException.rejected("SYSTEM_ERROR")).when(client).close("ZF1");
        assertThat(channel.confirmClosedUnpaid(candidate)).isNull();
        verify(client, org.mockito.Mockito.times(1)).query("ZF1");

        when(client.query("ZF1")).thenThrow(WechatPayException.unknown("NETWORK_ERROR", "超时"));
        assertThat(channel.confirmClosedUnpaid(candidate)).isNull();
        verify(payments, never()).close(any(), any());
        verify(payments, never()).fail(any(), any());
        verifyNoInteractions(writes, settlement);
    }

    @Test
    void closeAfterUpstreamCloseStillUserPayingOrConcurrentChangeKeepsOrderOpen() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        when(client.query("ZF1")).thenReturn(status("NOTPAY", null, null, null, null),
                status("USERPAYING", null, null, null, null));
        assertThat(channel.confirmClosedUnpaid(candidate)).isNull();
        verify(payments, never()).close(any(), any());

        when(client.query("ZF1")).thenReturn(status("CLOSED", null, null, null, null));
        when(payments.close("DD1", "ZF1")).thenReturn(0);
        assertThat(channel.confirmClosedUnpaid(candidate)).isNull();
    }

    @Test
    void revokedStateIsTreatedAsClosed() {
        when(payments.all("DD1")).thenReturn(List.of(txn("PENDING", 1)));
        when(client.query("ZF1")).thenReturn(status("REVOKED", null, null, null, null));
        when(payments.close("DD1", "ZF1")).thenReturn(1);

        assertThat(channel.confirmClosedUnpaid(candidate).reference()).isEqualTo("WXCLOSE:DD1:ZF1");
    }

    private static PaymentTransactions.Txn txn(String status, int priceVersion) {
        return new PaymentTransactions.Txn(11L, "ZF1", "DD1", "WECHAT", null, priceVersion,
                new BigDecimal("123.45"), status, null, 1);
    }

    private static WechatPayClient.PaymentStatus status(String state, String txnId, Instant time, Integer total,
                                                        String currency) {
        return new WechatPayClient.PaymentStatus(state, txnId, time, total, currency);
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
