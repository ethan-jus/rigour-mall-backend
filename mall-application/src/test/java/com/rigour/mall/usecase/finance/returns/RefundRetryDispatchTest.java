package com.rigour.mall.usecase.finance.returns;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation.Channel;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation.Receipt;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation.State;
import com.rigour.mall.usecase.finance.returns.SalesReturns.Attempt;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class RefundRetryDispatchTest {
    private static final Instant AT = Instant.parse("2026-12-22T03:05:00Z");
    private final Attempt retry = new Attempt("DD1", "TK1", "ZF1", new BigDecimal("20.02"), 2);
    private final Channel channel = mock();
    private final OrderReturns tasks = mock();
    private final SalesReturns sales = mock();

    @Test
    void closedAtChannelIsStillFailedAndDoesNotTriggerAnotherTransfer() {
        var job = poll("PENDING", new Receipt(retry, State.FAILED, "WX_REFUND_CLOSED", AT));
        job.reconcile();
        verify(channel).query(retry);
        verify(sales).fail(retry, "WX_REFUND_CLOSED", AT);
        verifyNoMoreInteractions(channel, sales);
    }

    @Test
    void verifiesOriginalRefundBeforeResubmissionAfterConfirmedAbsence() {
        var job = poll("PENDING", new Receipt(retry, State.NOT_FOUND, null, null));
        when(channel.submit(retry)).thenReturn(new Receipt(retry, State.PROCESSING, "WX1", AT));
        job.reconcile();
        var order = inOrder(channel, sales);
        order.verify(channel).query(retry);
        order.verify(sales).verifyDispatch(retry);
        order.verify(channel).submit(retry);
        order.verify(sales).processing(retry, AT);
        verifyNoMoreInteractions(channel, sales);
    }

    @Test
    void neverResubmitsAnAcceptedTransferIfTheChannelLosesItsRecord() {
        poll("PROCESSING", new Receipt(retry, State.NOT_FOUND, null, null)).reconcile();
        verify(channel, never()).submit(retry);
        verifyNoInteractions(sales);
    }

    @Test
    void staleOrUnknownQueryCannotTriggerRetryOrChangeAmounts() {
        var old = new Attempt("DD1", "TK1", "ZF1", retry.amount(), 1);
        poll("PENDING", new Receipt(old, State.NOT_FOUND, null, null)).reconcile();
        poll("PENDING", new Receipt(retry, State.UNKNOWN, null, null)).reconcile();
        verify(channel, never()).submit(retry);
        verifyNoInteractions(sales);
    }

    private RefundReconciliation poll(String status, Receipt result) {
        ObjectProvider<Channel> provider = mock();
        when(provider.getIfAvailable()).thenReturn(channel);
        when(tasks.pendingRefunds(0)).thenReturn(List.of(new OrderReturns.Dispatch(
                1L, retry.orderNo(), retry.refundNo(), retry.paymentNo(), retry.amount(), status, retry.attemptNo())));
        when(channel.query(retry)).thenReturn(result);
        return new RefundReconciliation(provider, tasks, sales);
    }
}
