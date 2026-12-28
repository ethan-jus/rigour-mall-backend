package com.rigour.mall.usecase.payment;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.finance.api.ledger.OrderReceivables;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CreditWechatSettlement;
import com.rigour.mall.usecase.trade.OrderFulfillmentRelease;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

class WechatPaymentSettlementTest {
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 12, 22, 1, 0);
    private static final LocalDateTime DEADLINE = LocalDateTime.of(2026, 12, 22, 2, 30);
    private static final LocalDateTime PAID = LocalDateTime.of(2026, 12, 22, 2, 5);

    private final TradeOrderAdministration writes = mock(TradeOrderAdministration.class);
    private final TradeOrderReads orders = mock(TradeOrderReads.class);
    private final PaymentTransactions payments = mock(PaymentTransactions.class);
    private final OrderFulfillmentRelease release = mock(OrderFulfillmentRelease.class);
    private final OrderReceivables receivables = mock(OrderReceivables.class);
    private final WechatPaymentSettlement settlement = new WechatPaymentSettlement(writes, orders, payments, release,
            receivables, mock(CreditWechatSettlement.class), noopTx());

    @BeforeEach
    void setUp() {
        when(writes.lockOrder("DD1")).thenReturn(1L);
    }

    @Test
    void marksPendingTxnSucceededThenReleasesOnTimeOrder() {
        when(payments.lock("DD1", "ZF1")).thenReturn(txn("PENDING", null, null));
        when(payments.claim(11L, "DD1", "ZF1", "4200001", PAID)).thenReturn(1);
        when(orders.find("DD1")).thenReturn(order(OrderWorkflowStatus.PENDING_PAY));

        settlement.confirmPaid("DD1", "ZF1", "4200001", PAID);

        var order = inOrder(writes, payments, release);
        order.verify(writes).lockOrder("DD1");
        order.verify(payments).lock("DD1", "ZF1");
        order.verify(payments).claim(11L, "DD1", "ZF1", "4200001", PAID);
        order.verify(release).releaseCash("DD1", "4200001");
        verify(receivables, never()).close(any(), any(), any(), any());
        verify(writes, never()).closeLatePayment(any(), any(Long.class), any(Integer.class), any(), any(), any());
    }

    @Test
    void replayOfSucceededPaymentStillRunsReleaseSelfHeal() {
        when(payments.lock("DD1", "ZF1")).thenReturn(txn("SUCCEEDED", "4200001", PAID));
        when(orders.find("DD1")).thenReturn(order(OrderWorkflowStatus.PENDING_PAY));

        settlement.confirmPaid("DD1", "ZF1", "4200001", PAID);

        verify(payments, never()).claim(any(Long.class), any(), any(), any(), any());
        verify(release).releaseCash("DD1", "4200001");
    }

    @Test
    void mismatchedEvidenceOnSucceededPaymentStopsWithoutReleasing() {
        var otherPaid = PAID.plusMinutes(1);
        when(payments.lock("DD1", "ZF1")).thenReturn(txn("SUCCEEDED", "4200001", otherPaid));

        settlement.confirmPaid("DD1", "ZF1", "4200001", PAID);

        verify(release, never()).releaseCash(any(), any());
        verify(payments, never()).claim(any(Long.class), any(), any(), any(), any());
    }

    @Test
    void occupiedChannelTxnMarksCurrentTxnForReconcile() {
        when(payments.lock("DD1", "ZF1")).thenReturn(txn("PENDING", null, null));
        when(payments.findOccupant("WECHAT", "4200001"))
                .thenReturn(new PaymentTransactions.Txn(12L, "ZF2", "DD2", "WECHAT", "4200001", 1,
                        new BigDecimal("123.45"), "SUCCEEDED", PAID, 1));
        when(payments.markReconcile("DD1", "ZF1")).thenReturn(1);

        settlement.confirmPaid("DD1", "ZF1", "4200001", PAID);

        verify(payments).markReconcile("DD1", "ZF1");
        verify(payments, never()).claim(any(Long.class), any(), any(), any(), any());
        verify(release, never()).releaseCash(any(), any());
    }

    @Test
    void duplicateKeyOnClaimFallsBackToReconcileInNewTransaction() {
        when(payments.lock("DD1", "ZF1")).thenReturn(txn("PENDING", null, null));
        when(payments.findOccupant("WECHAT", "4200001"))
                .thenReturn(null)
                .thenReturn(new PaymentTransactions.Txn(12L, "ZF2", "DD2", "WECHAT", "4200001", 1,
                        new BigDecimal("123.45"), "SUCCEEDED", PAID, 1));
        when(payments.claim(11L, "DD1", "ZF1", "4200001", PAID))
                .thenThrow(new DuplicateKeyException("uk_pay_channel_txn"));
        when(payments.markReconcile("DD1", "ZF1")).thenReturn(1);

        settlement.confirmPaid("DD1", "ZF1", "4200001", PAID);

        verify(payments).markReconcile("DD1", "ZF1");
        verify(release, never()).releaseCash(any(), any());
    }

    @Test
    void latePaymentClosesReceivableAndOrderThenRecordsClosedPayment() {
        when(payments.lock("DD1", "ZF1")).thenReturn(txn("PENDING", null, null));
        when(payments.claim(11L, "DD1", "ZF1", "4200001", DEADLINE.plusMinutes(5))).thenReturn(1);
        when(orders.find("DD1")).thenReturn(order(OrderWorkflowStatus.PENDING_PAY));

        settlement.confirmPaid("DD1", "ZF1", "4200001", DEADLINE.plusMinutes(5));

        var order = inOrder(receivables, writes, release);
        order.verify(receivables).close("DD1", null, new BigDecimal("123.45"), null);
        order.verify(writes).closeLatePayment("DD1", 1L, 1, new BigDecimal("123.45"), DEADLINE, "4200001");
        order.verify(release).releaseCash("DD1", "4200001");
    }

    @Test
    void businessFailureDuringSettlementMarksSucceededTxnForReconcile() {
        when(payments.lock("DD1", "ZF1")).thenReturn(txn("PENDING", null, null));
        when(payments.claim(11L, "DD1", "ZF1", "4200001", PAID)).thenReturn(1);
        when(orders.find("DD1")).thenReturn(order(OrderWorkflowStatus.PENDING_PAY));
        when(release.releaseCash("DD1", "4200001")).thenThrow(TradeError.RECEIPT_NOT_UNIQUE.exception());
        when(payments.reconcileSucceeded("DD1", "ZF1")).thenReturn(1);

        settlement.confirmPaid("DD1", "ZF1", "4200001", PAID);

        verify(payments).reconcileSucceeded("DD1", "ZF1");
    }

    @Test
    void closedOrderOnlyRecordsClosedPayment() {
        when(payments.lock("DD1", "ZF1")).thenReturn(txn("PENDING", null, null));
        when(payments.claim(11L, "DD1", "ZF1", "4200001", PAID)).thenReturn(1);
        when(orders.find("DD1")).thenReturn(order(OrderWorkflowStatus.CLOSED));

        settlement.confirmPaid("DD1", "ZF1", "4200001", PAID);

        verify(release).releaseCash("DD1", "4200001");
        verify(receivables, never()).close(any(), any(), any(), any());
        verify(writes, never()).closeLatePayment(any(), any(Long.class), any(Integer.class), any(), any(), any());
    }

    @Test
    void rejectsInvalidReferenceBeforeTouchingDatabase() {
        assertThatThrownBy(() -> settlement.confirmPaid("DD1", "ZF1", "bad id", PAID))
                .isInstanceOf(BizException.class)
                .satisfies(error -> org.assertj.core.api.Assertions.assertThat(((BizException) error).reason())
                        .isEqualTo(FinanceError.CASH_REFERENCE_REQUIRED));
        verifyNoInteractions(writes, payments, orders, release, receivables);
    }

    @Test
    void flagForReconcileLocksOrderBeforeMarkingTxn() {
        settlement.flagForReconcile("DD1", "ZF1");

        var order = inOrder(writes, payments);
        order.verify(writes).lockOrder("DD1");
        order.verify(payments).markReconcile("DD1", "ZF1");
    }

    private static PaymentTransactions.Txn txn(String status, String channelTxnNo, LocalDateTime paidAt) {
        return new PaymentTransactions.Txn(11L, "ZF1", "DD1", "WECHAT", channelTxnNo, 1,
                new BigDecimal("123.45"), status, paidAt, 1);
    }

    private static OrderHead order(OrderWorkflowStatus status) {
        BigDecimal amount = new BigDecimal("123.45");
        return new OrderHead(1L, "DD1", "UY1001", null, "PERSONAL", OrderSettlementMode.CASH, status, null, null,
                amount, BigDecimal.ZERO, amount, BigDecimal.ONE, "SYSTEM_QUOTE", 1L, CREATED, null, null, null,
                DEADLINE, null, null, null, BigDecimal.ZERO, null, null, null, null, 1);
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
