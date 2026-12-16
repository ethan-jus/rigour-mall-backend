package com.rigour.mall.usecase.trade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class OrderFulfillmentRecoveryTest {
    private final StaticListableBeanFactory beans = new StaticListableBeanFactory();
    private final TradeOrderAdministration orders = mock(TradeOrderAdministration.class);
    private final OrderFulfillmentDispatcher dispatcher = mock(OrderFulfillmentDispatcher.class);
    private final OrderFulfillmentRecovery job = newJob();

    private OrderFulfillmentRecovery newJob() {
        return new OrderFulfillmentRecovery(orders, beans.getBeanProvider(OrderFulfillment.class), dispatcher);
    }

    @AfterEach void shutdown() {
        job.stop();
    }

    @Test
    void missingWarehouseSkipsWorkAndNewInstancePicksUpUnconfirmedOrders() {
        job.scan();
        verifyNoInteractions(orders, dispatcher);
        beans.addBean("warehouse", mock(OrderFulfillment.class));
        when(orders.pendingFulfillments(null, 50)).thenReturn(List.of("DD101", "DD102"), List.of("DD101"));
        when(dispatcher.dispatch("DD101")).thenThrow(new IllegalStateException()).thenReturn(true);
        when(dispatcher.dispatch("DD102")).thenReturn(true);
        job.scan();
        job.stop();
        var restarted = newJob();
        try {
            restarted.scan();
        } finally {
            restarted.stop();
        }
        verify(dispatcher, times(2)).dispatch("DD101");
        verify(dispatcher).dispatch("DD102");
    }

    @Test
    void advancesPastLockedPageAndWrapsAfterLastPage() {
        beans.addBean("warehouse", mock(OrderFulfillment.class));
        var fullPage = IntStream.range(100, 150).mapToObj(i -> "DD" + i).toList();
        when(orders.pendingFulfillments(null, 50)).thenReturn(fullPage);
        when(orders.pendingFulfillments("DD149", 50)).thenReturn(List.of("DD150"));
        job.scan();
        job.scan();
        job.scan();
        verify(dispatcher, times(2)).dispatch("DD100");
        verify(dispatcher).dispatch("DD150");
        verify(orders, times(2)).pendingFulfillments(null, 50);
    }

    @Test
    void blockedWarehouseDoesNotBlockOrQueueSchedulerTicks() throws Exception {
        beans.addBean("warehouse", mock(OrderFulfillment.class));
        var entered = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var completed = new CountDownLatch(1);
        when(orders.pendingFulfillments(null, 50)).thenReturn(List.of("DD100"));
        when(dispatcher.dispatch("DD100")).thenAnswer(call -> {
            entered.countDown();
            boolean allowed = finish.await(5, TimeUnit.SECONDS);
            completed.countDown();
            return allowed;
        });
        try {
            job.retry();
            assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
            for (int i = 0; i < 20; i++) job.retry();
            assertThat(completed.getCount()).isOne();
        } finally {
            finish.countDown();
        }
        assertThat(completed.await(3, TimeUnit.SECONDS)).isTrue();
        verify(dispatcher, times(1)).dispatch("DD100");
    }
}
