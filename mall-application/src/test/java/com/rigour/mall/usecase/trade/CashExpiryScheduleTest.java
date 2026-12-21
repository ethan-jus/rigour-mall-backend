package com.rigour.mall.usecase.trade;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.rigour.mall.trade.api.ExpiringCash;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderSubmissionReceipt;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;

@SuppressWarnings("unchecked")
class CashExpiryScheduleTest {
    private static final LocalDateTime END = LocalDateTime.of(2026, 12, 21, 8, 0);
    private final TradeOrderAdministration commands = mock(TradeOrderAdministration.class);
    private final ObjectProvider<CashOrderExpiry.Channel> channels = mock(ObjectProvider.class);
    private final CashOrderExpiry.Channel channel = mock(CashOrderExpiry.Channel.class);
    private final CashOrderExpiry expiry = new CashOrderExpiry(channels, commands, null, null, null, null,
            mock(PlatformTransactionManager.class));
    private final ObjectProvider<TaskScheduler> timers = mock(ObjectProvider.class);
    private final TaskScheduler timer = mock(TaskScheduler.class);

    @Test
    void retriesFirstMissingConfirmationAfterContinuousFullBatches() {
        var first = rows(1, 50);
        var second = rows(51, 100);
        var later = END.plusMinutes(3);
        when(channels.getIfAvailable()).thenReturn(channel);
        when(commands.cashExpiryCutoff()).thenReturn(END, later);
        when(commands.expiredCash(null, END, 50)).thenReturn(first);
        when(commands.expiredCash(first.getLast(), END, 50)).thenReturn(second);
        when(commands.expiredCash(second.getLast(), END, 50)).thenReturn(List.of());
        when(commands.expiredCash(null, later, 50)).thenReturn(first);
        when(channel.confirmClosedUnpaid(first.getFirst())).thenThrow(new IllegalStateException("timeout"));
        for (int i = 0; i < 4; i++) expiry.scan();
        verify(commands, times(2)).cashExpiryCutoff();
        verify(commands).expiredCash(second.getLast(), END, 50);
        verify(channel, times(2)).confirmClosedUnpaid(first.getFirst());
        verify(channel).confirmClosedUnpaid(second.getLast());
        verify(commands, never()).lockOrder(any());
    }

    @Test
    void schedulesOnlyPositiveCashThenReloadsByOrderNumberBeforeCallingChannel() {
        when(timers.getObject()).thenReturn(timer);
        when(channels.getIfAvailable()).thenReturn(channel);
        var job = new CashExpirySchedule(timers, expiry, "0 * * * * *");
        var receipt = submitted(OrderSettlementMode.CASH, BigDecimal.TEN);
        new CashExpirySchedule(timers, expiry, "-").committed(receipt);
        job.committed(submitted(OrderSettlementMode.CREDIT, BigDecimal.TEN));
        job.committed(submitted(OrderSettlementMode.CASH, BigDecimal.ZERO));
        verifyNoInteractions(timer);
        job.committed(receipt);
        var task = ArgumentCaptor.forClass(Runnable.class);
        verify(timer).schedule(task.capture(), eq(END.toInstant(ZoneOffset.UTC).plusMillis(1)));
        var changed = new ExpiringCash(1L, "DD1", 2L, 2, BigDecimal.ONE, END);
        when(commands.expiredCashOrder("DD1")).thenReturn(null, changed);
        task.getValue().run();
        verifyNoInteractions(channel);
        expiry.onDeadline("DD1");
        verify(channel).confirmClosedUnpaid(changed);
        verify(commands, never()).lockOrder(any());
    }

    @Test
    void rejectedDeliveryDoesNotFailSubmittedOrderOrPreventRegularRecovery() {
        when(timers.getObject()).thenReturn(timer);
        when(timer.schedule(any(Runnable.class), any(java.time.Instant.class))).thenThrow(new RejectedExecutionException());
        new CashExpirySchedule(timers, expiry, "0 * * * * *").committed(submitted(OrderSettlementMode.CASH, BigDecimal.TEN));
        when(channels.getIfAvailable()).thenReturn(channel);
        when(commands.cashExpiryCutoff()).thenReturn(END);
        var item = rows(1, 1).getFirst();
        when(commands.expiredCash(null, END, 50)).thenReturn(List.of(item));
        expiry.scan();
        verify(channel).confirmClosedUnpaid(item);
    }

    private static OrderSubmissionReceipt submitted(OrderSettlementMode mode, BigDecimal amount) {
        return new OrderSubmissionReceipt(1L, "DD1", 1L, 1, mode, amount, END, null);
    }

    private static List<ExpiringCash> rows(long first, long last) {
        return LongStream.rangeClosed(first, last).mapToObj(i ->
                new ExpiringCash(i, "DD" + i, 1, 1, BigDecimal.TEN, END.minusSeconds(1))).toList();
    }
}
