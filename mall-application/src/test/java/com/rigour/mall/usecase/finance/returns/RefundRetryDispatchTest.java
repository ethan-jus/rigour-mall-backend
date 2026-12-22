package com.rigour.mall.usecase.finance.returns;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class RefundRetryDispatchTest {
    private static final Instant AT = Instant.parse("2026-12-22T03:05:00Z");
    private final Attempt retry = new Attempt("DD1", "TK1", "ZF1", new BigDecimal("20.02"), 2);
    private final Channel channel = mock();
    private final OrderReturns tasks = mock();
    private final SalesReturns sales = mock();
    private final StringRedisTemplate redis = mock();
    private final ValueOperations<String, String> values = mock();
    private final AtomicReference<String> holder = new AtomicReference<>();
    private static final String KEY = "rigour:mall:finance:refund:dispatch:TK1:2";

    @Test
    void closedAtChannelIsStillFailedAndDoesNotTriggerAnotherTransfer() {
        var job = poll("PENDING", new Receipt(retry, State.FAILED, "WX_REFUND_CLOSED", AT));
        job.reconcile();
        verify(channel).query(retry);
        verify(sales).fail(retry, "WX_REFUND_CLOSED", AT);
        verifyNoMoreInteractions(channel, sales);
    }

    @Test
    void contradictoryAbsenceAfterClosureRemainsQueryOnlyAndLaterSuccessIsProcessed() {
        var job = poll("PENDING", new Receipt(retry, State.NOT_FOUND, null, null));
        when(tasks.pendingRefunds(0)).thenReturn(List.of(new OrderReturns.Dispatch(
                1L, retry.orderNo(), retry.refundNo(), retry.paymentNo(), retry.amount(), "PENDING", 2, true)));
        job.reconcile();
        job.reconcile();
        verifyNoInteractions(sales);
        when(channel.query(retry)).thenReturn(new Receipt(retry, State.SUCCEEDED, "WX1", AT));
        job.reconcile();
        verify(channel, never()).submit(retry);
        verify(sales).confirm(retry, "WX1", AT);
        verifyNoMoreInteractions(sales);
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

    @Test
    void simultaneousConfirmedAbsenceAtTwoInstancesAllowsOnlyOneSubmission() throws Exception {
        var absent = new Receipt(retry, State.NOT_FOUND, null, null);
        var first = poll("PENDING", absent);
        var second = poll("PENDING", absent);
        var bothRead = new CyclicBarrier(2);
        when(channel.query(retry)).thenAnswer(call -> {
            bothRead.await(5, TimeUnit.SECONDS);
            return absent;
        });
        when(channel.submit(retry)).thenReturn(new Receipt(retry, State.PROCESSING, "WX1", AT));
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(first::reconcile);
            var b = pool.submit(second::reconcile);
            a.get(10, TimeUnit.SECONDS);
            b.get(10, TimeUnit.SECONDS);
        }
        verify(channel, times(2)).query(retry);
        verify(sales).verifyDispatch(retry);
        verify(channel).submit(retry);
        verify(sales).processing(retry, AT);
    }

    @Test
    void uncertainSubmissionKeepsReservationButDoesNotBlockConfirmation() {
        var job = poll("PENDING", new Receipt(retry, State.NOT_FOUND, null, null));
        when(channel.submit(retry)).thenThrow(new IllegalStateException("提交超时"));
        job.reconcile();
        job.reconcile();
        when(channel.query(retry)).thenReturn(new Receipt(retry, State.SUCCEEDED, "WX1", AT));
        job.reconcile();
        verify(channel, times(3)).query(retry);
        verify(channel).submit(retry);
        verify(sales).confirm(retry, "WX1", AT);
    }

    @Test
    void absenceMustBeConfirmedAgainAfterReservationExpires() {
        var absent = new Receipt(retry, State.NOT_FOUND, null, null);
        var job = poll("PENDING", absent);
        when(channel.submit(retry)).thenReturn(new Receipt(retry, State.UNKNOWN, null, null),
                new Receipt(retry, State.PROCESSING, "WX2", AT));
        job.reconcile();
        holder.set(null);
        when(channel.query(retry)).thenReturn(new Receipt(retry, State.UNKNOWN, null, null), absent);
        job.reconcile();
        verify(channel).submit(retry);
        job.reconcile();
        verify(channel, times(3)).query(retry);
        verify(channel, times(2)).submit(retry);
        verify(sales, times(2)).verifyDispatch(retry);
        verify(sales).processing(retry, AT);
    }

    @Test
    void unavailableStoreExpiredOwnerAndChangedTaskNeverSendFunds() {
        var job = poll("PENDING", new Receipt(retry, State.NOT_FOUND, null, null));
        when(redis.opsForValue()).thenThrow(new IllegalStateException("占位不可用")).thenReturn(values);
        job.reconcile();
        verifyNoInteractions(sales);
        when(values.get(KEY)).thenReturn("后来持有者");
        job.reconcile();
        verify(sales).verifyDispatch(retry);
        holder.set(null);
        doThrow(new IllegalStateException("已进入下一轮")).when(sales).verifyDispatch(retry);
        job.reconcile();
        verify(sales, times(2)).verifyDispatch(retry);
        verify(channel, never()).submit(retry);
    }

    private RefundReconciliation poll(String status, Receipt result) {
        ObjectProvider<Channel> provider = mock();
        when(provider.getIfAvailable()).thenReturn(channel);
        when(tasks.pendingRefunds(0)).thenReturn(List.of(new OrderReturns.Dispatch(
                1L, retry.orderNo(), retry.refundNo(), retry.paymentNo(), retry.amount(), status, retry.attemptNo())));
        when(channel.query(retry)).thenReturn(result);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(eq(KEY), anyString(), eq(Duration.ofSeconds(30))))
                .thenAnswer(call -> holder.compareAndSet(null, call.getArgument(1)));
        when(values.get(KEY)).thenAnswer(call -> holder.get());
        return new RefundReconciliation(provider, tasks, sales, redis, 10);
    }
}
