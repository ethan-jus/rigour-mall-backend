package com.rigour.mall.usecase.trade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.DispatchWarehouse;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.trade.api.OrderAddress;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import tools.jackson.databind.ObjectMapper;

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
    void warehouseConflictDefersOnlyThisOrderAndPicksItUpAgainAfterRecovery() {
        beans.addBean("warehouse", mock(OrderFulfillment.class));
        var now = Instant.parse("2026-12-19T06:10:00Z");
        when(orders.pendingFulfillments(null, 50)).thenReturn(
                List.of("DD101", "DD102"), List.of("DD101", "DD102"), List.of("DD101"), List.of("DD101"));
        when(dispatcher.dispatch("DD101")).thenThrow(BizException.stateConflict("默认发货仓已停用")).thenReturn(true);
        when(dispatcher.dispatch("DD102")).thenThrow(new IllegalStateException("仓储暂时不可用")).thenReturn(true);
        job.scan(now);
        job.scan(now.plusSeconds(5));
        job.scan(now.plusSeconds(59));
        verify(dispatcher).dispatch("DD101");
        verify(dispatcher, times(2)).dispatch("DD102");
        job.scan(now.plusSeconds(60));
        verify(dispatcher, times(2)).dispatch("DD101");
    }

    @Test
    void neverFillsMissingWarehouseAfterAnyWarehousingActivity() {
        var warehouse = mock(OrderFulfillment.class);
        beans.addBean("warehouse", warehouse);
        var reads = mock(TradeOrderReads.class);
        var routes = mock(OrderSupplyReads.class);
        var service = new OrderFulfillmentDispatcher(orders, reads, beans.getBeanProvider(OrderFulfillment.class),
                routes, new ObjectMapper());
        when(orders.lockPendingFulfillment("DD103")).thenReturn(103L);
        when(reads.lines(103L)).thenReturn(List.of(new OrderReadLine(103L, 12L, "待发商品", null, 2, 0, 0,
                null, null, "SALE", "SP", "SKU", null, null, null,
                null, null, null, null, null, null, null, null)));
        when(routes.operationalOrders(Map.of(103L, "DD103"))).thenReturn(List.of(103L));
        when(reads.address(103L)).thenReturn(new OrderAddress(null, null, null, "410300", null, null));
        when(routes.dispatchCandidates("410300", true)).thenReturn(List.of(new DispatchWarehouse("HQ", "总部仓", true)));
        when(orders.assignMissingWarehouses("DD103", "HQ")).thenReturn(1);
        assertThatThrownBy(() -> service.dispatch("DD103")).isInstanceOf(BizException.class)
                .hasMessageContaining("已有仓储记录");
        verify(orders, never()).assignMissingWarehouses("DD103", "HQ");
        verifyNoInteractions(warehouse);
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
