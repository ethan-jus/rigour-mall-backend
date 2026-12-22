package com.rigour.mall.usecase.finance.returns;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation.Receipt;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation.State;
import com.rigour.mall.usecase.finance.returns.SalesReturns.Attempt;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class RefundReconciliationTest {
    private static final Instant OCCURRED = Instant.parse("2026-12-22T03:05:00Z");
    private final ObjectProvider<RefundReconciliation.Channel> provider = mock(ObjectProvider.class);
    private final OrderReturns tasks = mock(OrderReturns.class);
    private final SalesReturns sales = mock(SalesReturns.class);
    private final RefundReconciliation.Channel channel = mock(RefundReconciliation.Channel.class);
    private final RefundReconciliation reconciliation = new RefundReconciliation(provider, tasks, sales, mock(), 10);
    private final Attempt attempt = new Attempt("DD1", "TK1", "ZF1", new BigDecimal("50.00"), 1);

    @Test
    void reconcileRefundConfirmsSucceededReceipt() {
        givenEntry(entry("PENDING", "PROCESSING"));
        when(provider.getIfAvailable()).thenReturn(channel);
        when(channel.query(attempt)).thenReturn(new Receipt(attempt, State.SUCCEEDED, "5000001", OCCURRED));

        reconciliation.reconcileRefund("DD1", "TK1");

        verify(sales).confirm(attempt, "5000001", OCCURRED);
    }

    @Test
    void reconcileRefundForwardsProcessingAndFailedStates() {
        givenEntry(entry("PENDING", "PROCESSING"));
        when(provider.getIfAvailable()).thenReturn(channel);
        when(channel.query(attempt)).thenReturn(new Receipt(attempt, State.PROCESSING, "5000001", OCCURRED));

        reconciliation.reconcileRefund("DD1", "TK1");
        verify(sales).processing(attempt, OCCURRED);

        when(channel.query(attempt)).thenReturn(new Receipt(attempt, State.FAILED, "WX_REFUND_ABNORMAL", OCCURRED));
        reconciliation.reconcileRefund("DD1", "TK1");
        verify(sales).fail(attempt, "WX_REFUND_ABNORMAL", OCCURRED);
    }

    @Test
    void reconcileRefundSkipsCompletedMissingOrUnknownReceipts() {
        when(provider.getIfAvailable()).thenReturn(channel);
        givenEntry(entry("COMPLETED", "SUCCEEDED"));
        reconciliation.reconcileRefund("DD1", "TK1");
        verifyNoInteractions(channel);

        givenEntry(entry("PENDING", "PROCESSING"));
        when(channel.query(attempt)).thenReturn(new Receipt(attempt, State.NOT_FOUND, null, null));
        reconciliation.reconcileRefund("DD1", "TK1");

        var wrong = new Attempt("DD1", "TK1", "ZF1", new BigDecimal("50.00"), 2);
        when(channel.query(attempt)).thenReturn(new Receipt(wrong, State.SUCCEEDED, "5000001", OCCURRED));
        reconciliation.reconcileRefund("DD1", "TK1");

        verify(sales, never()).confirm(any(), any(), any());
        verify(sales, never()).fail(any(), any(), any());
        verify(sales, never()).processing(any(), any());
    }

    @Test
    void reconcileRefundIsNoOpWhenChannelOrRecordMissing() {
        when(provider.getIfAvailable()).thenReturn(null);
        reconciliation.reconcileRefund("DD1", "TK1");
        verifyNoInteractions(tasks, sales);

        when(provider.getIfAvailable()).thenReturn(channel);
        when(tasks.entries("DD1")).thenReturn(List.of());
        reconciliation.reconcileRefund("DD1", "TK1");
        verifyNoInteractions(channel, sales);

        assertThat(attempt.attemptNo()).isEqualTo(1);
    }

    private void givenEntry(OrderReturns.Entry entry) {
        when(tasks.entries("DD1")).thenReturn(List.of(entry));
    }

    private static OrderReturns.Entry entry(String status, String refundStatus) {
        LocalDateTime time = LocalDateTime.of(2026, 12, 22, 3, 5);
        boolean succeeded = "SUCCEEDED".equals(refundStatus);
        return new OrderReturns.Entry(21L, "DD1", "SH1", "YS1", "REFUND_CASH", new BigDecimal("50.00"), status,
                "TK1", "ZF1", succeeded ? "5000001" : null, refundStatus, new BigDecimal("50.00"),
                succeeded ? time : null, 1, refundStatus, time, null);
    }
}
