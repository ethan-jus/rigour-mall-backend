package com.rigour.mall.usecase.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.identity.api.CustomerError;
import com.rigour.mall.identity.api.MemberAuth;
import com.rigour.mall.integration.wechatpay.WechatPayClient;
import com.rigour.mall.integration.wechatpay.WechatPayException;
import com.rigour.mall.integration.wechatpay.WechatPayProperties;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CreditWechatSettlement;
import com.rigour.mall.usecase.trade.CashPaymentPreparation;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

class WechatPrepaymentTest {
    private static final Instant NOW = Instant.parse("2026-12-22T02:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Instant DEADLINE = Instant.parse("2026-12-22T02:30:00Z");
    private static final WechatPayProperties READY = new WechatPayProperties(true, "wx-app", "1900000109",
            "k".repeat(32), "MERCHANT_SERIAL_1", "private", "public", "PUB_KEY_ID_TEST",
            "https://mall.example.com/api/callback/v1/wechatpay/payments",
            "https://mall.example.com/api/callback/v1/wechatpay/refunds",
            "https://api.mch.weixin.qq.com", 1, 2);

    private final CashPaymentPreparation preparation = mock(CashPaymentPreparation.class);
    private final PaymentTransactions payments = mock(PaymentTransactions.class);
    private final WechatPayClient client = mock(WechatPayClient.class);
    private final MemberAuth members = mock(MemberAuth.class);
    private final CheckoutBuyerReads buyers = mock(CheckoutBuyerReads.class);
    private final TradeOrderReads orders = mock(TradeOrderReads.class);
    private final WechatPaymentSettlement settlement = mock(WechatPaymentSettlement.class);
    private final IdGenerator ids = mock(IdGenerator.class);
    private final CreditWechatSettlement credit = mock(CreditWechatSettlement.class);
    private WechatPrepayment prepayment;

    @BeforeEach
    void setUp() {
        prepayment = new WechatPrepayment(READY, preparation, payments, client, members, buyers, orders,
                settlement, ids, credit, CLOCK, noopTx());
        when(members.ownsBinding(1001L, "wx-app", "oOpen_1")).thenReturn(true);
        when(buyers.findActiveBuyer(1001L)).thenReturn(
                new CheckoutBuyer(1001L, "UY1001", "13800138000", LocalDateTime.of(2026, 12, 1, 0, 0), 2));
        when(orders.find("DD1")).thenReturn(order(OrderWorkflowStatus.PENDING_PAY));
    }

    @Test
    void repaymentUsesLockedNetAmountAndIndependentExpiry() {
        var order = creditOrder();
        when(orders.find("DD1")).thenReturn(order);
        when(credit.lockAmount(order)).thenReturn(9000L);
        when(ids.nextId()).thenReturn(9001L);
        when(payments.insert(any())).thenReturn(1);
        var params = new WechatPayClient.JsapiPay("wx-app", "1700000000", "nonce", "prepay_id=wx1", "RSA", "sign");
        when(client.prepay(any())).thenReturn(params);

        assertThat(prepayment.repay(1001L, "wx-app", "oOpen_1", "DD1", 1)).isEqualTo(params);
        verify(payments).insert(new PaymentTransactions.NewTxn(9001L, "ZF9001", "DD1", "WECHAT", "CNY",
                1, new BigDecimal("90.00"), LocalDateTime.ofInstant(NOW.plusSeconds(900), ZoneOffset.UTC)));
        verify(client).prepay(new WechatPayClient.JsapiOrder("ZF9001", "商城账期还款 DD1", 9000L,
                NOW.plusSeconds(900), "oOpen_1"));
        verifyNoInteractions(preparation);
    }

    @Test
    void repaymentRejectsCashAndOtherBuyersBeforePaymentLookup() {
        assertThatThrownBy(() -> prepayment.repay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class);
        var order = creditOrder();
        when(orders.find("DD1")).thenReturn(order);
        when(order.userNo()).thenReturn("OTHER");
        assertThatThrownBy(() -> prepayment.repay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class);
        verifyNoInteractions(payments, client, credit);
    }

    @Test
    void missingWechatOrderDuringCreationCannotRaceAnotherRepayment() {
        var order = creditOrder();
        when(orders.find("DD1")).thenReturn(order);
        var pending = txn("ZF1", "PENDING", 1);
        when(payments.all("DD1")).thenReturn(List.of(pending));
        when(payments.repaymentExpiry("ZF1")).thenReturn(DEADLINE.atOffset(ZoneOffset.UTC).toLocalDateTime());
        when(client.query("ZF1")).thenReturn(new WechatPayClient.PaymentStatus("NOT_EXIST", null, null, null, null));

        assertThatThrownBy(() -> prepayment.repay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class);
        verify(payments, never()).close(any(), any());
        verify(payments, never()).insert(any());
        verify(client, never()).prepay(any());
        prepayment.recoverExpired(pending);
        verify(payments).close("DD1", "ZF1");
    }

    @Test
    void recoveryQueriesPendingAndReplaysUnfinishedSettlementWithoutNewCharge() {
        var pending = txn("ZF1", "PENDING", 1);
        var paid = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);
        var recorded = new PaymentTransactions.Txn(2L, "ZF2", "DD2", "WECHAT", "4200002", 1,
                BigDecimal.TEN, "SUCCEEDED", paid, 2);
        when(payments.expiredRepayments(0, 20)).thenReturn(List.of(pending, recorded));
        when(client.query("ZF1")).thenReturn(new WechatPayClient.PaymentStatus("SUCCESS", "4200001",
                NOW, 12345, "CNY"));

        new CreditRepaymentRecovery(READY, payments, prepayment).recover();

        verify(settlement).confirmPaid("DD1", "ZF1", "4200001", paid);
        verify(settlement).confirmPaid("DD2", "ZF2", "4200002", paid);
        verify(client, never()).prepay(any());
        verify(payments, never()).insert(any());
    }

    private static OrderHead creditOrder() {
        var order = mock(OrderHead.class);
        when(order.orderNo()).thenReturn("DD1");
        when(order.userNo()).thenReturn("UY1001");
        when(order.settlementMode()).thenReturn(OrderSettlementMode.CREDIT);
        when(order.pricingVersion()).thenReturn(1);
        when(order.payableAmount()).thenReturn(new BigDecimal("123.45"));
        return order;
    }

    @Test
    void createsPendingTxnThenCallsWechatAndReturnsParams() {
        when(payments.all("DD1")).thenReturn(List.of());
        when(preparation.lockPayable(1001L, "DD1", 1)).thenReturn(
                new CashPaymentPreparation.Payable("DD1", 1, 12345L, DEADLINE));
        when(ids.nextId()).thenReturn(9001L);
        when(payments.insert(any())).thenReturn(1);
        var params = new WechatPayClient.JsapiPay("wx-app", "1700000000", "nonce", "prepay_id=wx1", "RSA", "sign");
        when(client.prepay(any())).thenReturn(params);

        var result = prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1);

        assertThat(result).isEqualTo(params);
        var newTxn = ArgumentCaptor.forClass(PaymentTransactions.NewTxn.class);
        verify(payments).insert(newTxn.capture());
        assertThat(newTxn.getValue()).isEqualTo(new PaymentTransactions.NewTxn(9001L, "ZF9001", "DD1",
                "WECHAT", "CNY", 1, new BigDecimal("123.45"), null));
        var requested = ArgumentCaptor.forClass(WechatPayClient.JsapiOrder.class);
        verify(client).prepay(requested.capture());
        assertThat(requested.getValue()).isEqualTo(
                new WechatPayClient.JsapiOrder("ZF9001", "商城订单 DD1", 12345L, DEADLINE, "oOpen_1"));
        verifyNoInteractions(settlement);
    }

    @Test
    void closesExistingPendingWechatOrderBeforeCreatingNewTxn() {
        var pending = txn("ZF1", "PENDING", 1);
        when(payments.all("DD1")).thenReturn(List.of(pending), List.of());
        when(client.query("ZF1")).thenReturn(new WechatPayClient.PaymentStatus("NOTPAY", null, null, null, null),
                new WechatPayClient.PaymentStatus("CLOSED", null, null, null, null));
        when(preparation.lockPayable(1001L, "DD1", 1)).thenReturn(
                new CashPaymentPreparation.Payable("DD1", 1, 12345L, DEADLINE));
        when(ids.nextId()).thenReturn(9001L);
        when(payments.insert(any())).thenReturn(1);
        when(client.prepay(any())).thenReturn(
                new WechatPayClient.JsapiPay("wx-app", "1", "n", "prepay_id=wx2", "RSA", "s"));

        prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1);

        verify(client).close("ZF1");
        verify(payments).close("DD1", "ZF1");
        verify(payments).insert(any());
        verify(settlement, never()).confirmPaid(any(), any(), any(), any());
    }

    @ParameterizedTest
    @CsvSource({
        // 订单版本、请求版本、流水版本。第三行模拟读完订单后另一端调价并完成新预付。
        "2, 1, 2",
        "2, 3, 2",
        "1, 1, 2",
        "2, 1, 1",
        "2, 2, 1"
    })
    void staleOrFutureVersionNeverTouchesPending(int current, int requested, int pending) {
        when(orders.find("DD1")).thenReturn(order(OrderWorkflowStatus.PENDING_PAY, current));
        when(payments.all("DD1")).thenReturn(List.of(txn("ZF1", "PENDING", pending)));
        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", requested))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.reason()).isEqualTo(TradeError.PAYMENT_PRICE_CHANGED));
        verifyNoInteractions(client, preparation, settlement);
        verifyNoPaymentWrite();
    }

    @ParameterizedTest
    @CsvSource({
        "DD2, WECHAT, 123.45, PENDING,   72000262",
        "DD1, OTHER,  123.45, PENDING,   72000262",
        "DD1, WECHAT, 123.44, PENDING,   71000057",
        "DD1, WECHAT, 123.451,PENDING,   71000057",
        "DD1, WECHAT,       , PENDING,   71000057",
        "DD1, WECHAT, 123.44, SUCCEEDED, 71000057"
    })
    void rejectsUnrelatedOrIncorrectPaymentBeforeQueryOrSettlement(
            String orderNo, String channel, BigDecimal amount, String status, String reason) {
        var record = new PaymentTransactions.Txn(1L, "ZF1", orderNo, channel, "4200001", 1, amount,
                status, LocalDateTime.ofInstant(NOW, ZoneOffset.UTC), 1);
        when(payments.all("DD1")).thenReturn(List.of(record));

        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.reason().number()).isEqualTo(reason));
        verifyNoInteractions(client, preparation, settlement);
        verifyNoPaymentWrite();
    }

    @ParameterizedTest
    @CsvSource({"NOTPAY, 12344, CNY", "USERPAYING, 12345, USD", "CLOSED, 12344, CNY", "PAYERROR, 12346, CNY"})
    void mismatchedQueryDoesNotCloseOrReplacePending(String state, int fen, String currency) {
        when(payments.all("DD1")).thenReturn(List.of(txn("ZF1", "PENDING", 1)));
        when(client.query("ZF1")).thenReturn(new WechatPayClient.PaymentStatus(state, null, null, fen, currency));
        assertUnknownResult();
        verify(client, never()).close(any());
    }

    @Test
    void mismatchedRequeryDoesNotConfirmClosureOrAllowRetry() {
        when(payments.all("DD1")).thenReturn(List.of(txn("ZF1", "PENDING", 1)));
        when(client.query("ZF1")).thenReturn(new WechatPayClient.PaymentStatus("NOTPAY", null, null, 12345, "CNY"),
                new WechatPayClient.PaymentStatus("CLOSED", null, null, 12344, "CNY"));
        assertUnknownResult();
        verify(client).close("ZF1");
    }

    private void assertUnknownResult() {
        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.reason()).isEqualTo(FinanceError.WECHAT_PAY_UNKNOWN));
        verifyNoInteractions(preparation, settlement);
        verifyNoPaymentWrite();
    }

    private void verifyNoPaymentWrite() {
        verify(payments, never()).close(any(), any());
        verify(payments, never()).fail(any(), any());
        verify(payments, never()).insert(any());
    }

    @Test
    void rejectsDifferentTxnReturnedAfterAmbiguousPrepaymentRejection() {
        prepareCreate();
        when(client.prepay(any())).thenThrow(WechatPayException.rejected("ORDERPAID"));
        when(payments.find("ZF9001")).thenReturn(txn("ZF2", "PENDING", 1));
        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.reason()).isEqualTo(FinanceError.PAYMENT_TXN_STATE_CONFLICT));

        verify(client, never()).query(any());
        verify(client, never()).close(any());
        verify(payments, never()).close(any(), any());
        verifyNoInteractions(settlement);
    }

    @Test
    void settlesWhenPendingOrderAlreadyPaidAtWechat() {
        when(payments.all("DD1")).thenReturn(List.of(txn("ZF1", "PENDING", 1)));
        when(client.query("ZF1")).thenReturn(new WechatPayClient.PaymentStatus("SUCCESS", "4200001",
                Instant.parse("2026-12-22T02:05:00Z"), 12345, "CNY"));

        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(TradeError.PAYMENT_NOT_ALLOWED));

        verify(settlement).confirmPaid("DD1", "ZF1", "4200001", LocalDateTime.of(2026, 12, 22, 2, 5));
        verify(client, never()).close("ZF1");
        verify(payments, never()).insert(any());
    }

    @Test
    void blocksNewPaymentWhenReconcileNeeded() {
        when(payments.all("DD1")).thenReturn(List.of(txn("ZF1", "RECONCILE_NEEDED", 1)));

        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(FinanceError.PAYMENT_TXN_STATE_CONFLICT));
        verifyNoInteractions(client, preparation);
    }

    @Test
    void unknownPrepayFailureKeepsPendingWithoutFailingTxn() {
        prepareCreate();
        when(client.prepay(any())).thenThrow(WechatPayException.unknown("NETWORK_ERROR", "超时"));

        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(FinanceError.WECHAT_PAY_UNKNOWN));
        verify(payments, never()).fail(any(), any());
        verify(client, never()).query(any());
    }

    @Test
    void paramRejectionFailsPendingTxn() {
        prepareCreate();
        when(client.prepay(any())).thenThrow(WechatPayException.rejected("PARAM_ERROR"));

        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(FinanceError.WECHAT_PAY_REJECTED));
        verify(payments).fail("DD1", "ZF9001");
        verify(client, never()).query(any());
    }

    @Test
    void orderPaidRejectionQueriesAndSettlesInsteadOfRetrying() {
        prepareCreate();
        when(client.prepay(any())).thenThrow(WechatPayException.rejected("ORDERPAID"));
        when(payments.find("ZF9001")).thenReturn(txn("ZF9001", "PENDING", 1));
        when(client.query("ZF9001")).thenReturn(new WechatPayClient.PaymentStatus("SUCCESS", "4200002",
                Instant.parse("2026-12-22T02:01:00Z"), 12345, "CNY"));

        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(TradeError.PAYMENT_NOT_ALLOWED));
        verify(settlement).confirmPaid("DD1", "ZF9001", "4200002", LocalDateTime.of(2026, 12, 22, 2, 1));
        verify(payments, never()).fail(any(), any());
    }

    @Test
    void rejectsUnboundSessionLegacyTokenAndInsufficientDeadline() {
        when(members.ownsBinding(1001L, "wx-app", "oOpen_1")).thenReturn(false);
        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.MEMBER_WECHAT_BINDING_MISSING));
        assertThatThrownBy(() -> prepayment.prepay(1001L, null, null, "DD1", 1))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(CustomerError.MEMBER_WECHAT_BINDING_MISSING));
        verifyNoInteractions(preparation, client);

        when(members.ownsBinding(1001L, "wx-app", "oOpen_1")).thenReturn(true);
        when(payments.all("DD1")).thenReturn(List.of());
        when(preparation.lockPayable(1001L, "DD1", 1)).thenReturn(new CashPaymentPreparation.Payable("DD1", 1, 12345L,
                NOW.plusSeconds(30)));
        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(TradeError.PAYMENT_DEADLINE_PASSED));
        verify(payments, never()).insert(any());
    }

    @Test
    void rejectsOtherMemberOrderAndDisabledChannel() {
        when(orders.find("DD1")).thenReturn(order(OrderWorkflowStatus.PENDING_PAY));
        when(buyers.findActiveBuyer(1001L)).thenReturn(
                new CheckoutBuyer(1001L, "UY9999", "13800138000", null, 2));
        assertThatThrownBy(() -> prepayment.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason()).isEqualTo(TradeError.ORDER_INVISIBLE));

        var disabled = new WechatPrepayment(new WechatPayProperties(false, "wx-app", "1900000109", "k".repeat(32),
                "MERCHANT_SERIAL_1", "private", "public", "PUB_KEY_ID_TEST", READY.notifyUrl(), READY.refundNotifyUrl(),
                "https://api.mch.weixin.qq.com", 1, 2), preparation, payments, client, members, buyers, orders,
                settlement, ids, credit, CLOCK, noopTx());
        assertThatThrownBy(() -> disabled.prepay(1001L, "wx-app", "oOpen_1", "DD1", 1))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(FinanceError.WECHAT_PAY_DISABLED));
    }

    private void prepareCreate() {
        when(payments.all("DD1")).thenReturn(List.of());
        when(preparation.lockPayable(1001L, "DD1", 1)).thenReturn(
                new CashPaymentPreparation.Payable("DD1", 1, 12345L, DEADLINE));
        when(ids.nextId()).thenReturn(9001L);
        when(payments.insert(any())).thenReturn(1);
    }

    private static PaymentTransactions.Txn txn(String txnNo, String status, int priceVersion) {
        return new PaymentTransactions.Txn(1L, txnNo, "DD1", "WECHAT", null, priceVersion,
                new BigDecimal("123.45"), status, null, 1);
    }

    private static OrderHead order(OrderWorkflowStatus status) {
        return order(status, 1);
    }

    private static OrderHead order(OrderWorkflowStatus status, int pricingVersion) {
        BigDecimal amount = new BigDecimal("123.45");
        return new OrderHead(1L, "DD1", "UY1001", null, "PERSONAL", OrderSettlementMode.CASH, status, null, null,
                amount, BigDecimal.ZERO, amount, BigDecimal.ONE, "SYSTEM_QUOTE", 1L,
                LocalDateTime.of(2026, 12, 22, 1, 0), null, null, null,
                LocalDateTime.of(2026, 12, 22, 2, 30), null, null, null, BigDecimal.ZERO,
                null, null, null, null, pricingVersion);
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
