package com.rigour.mall.usecase.finance.ledger;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.ledger.CashPaymentCandidate;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import com.rigour.mall.usecase.trade.OrderFulfillmentRelease;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class CashPaymentRecoveryTest {
    private static final LocalDateTime SINCE = LocalDateTime.of(2026, 12, 16, 7, 30);
    private final FinanceLedgers finance = mock(FinanceLedgers.class);
    private final TradeOrderReads orders = mock(TradeOrderReads.class);
    private final OrderFulfillmentRelease release = mock(OrderFulfillmentRelease.class);
    private final ClosedCashPaymentMapper closed = mock(ClosedCashPaymentMapper.class);
    private final CashPaymentSettlement settlement = mock(CashPaymentSettlement.class);

    @Test
    void requiresExplicitCutoffWithOffset() {
        assertThatThrownBy(() -> new CashPaymentRecovery(finance, orders, settlement, release, closed, "2026-12-16"))
                .isInstanceOf(DateTimeParseException.class);
    }

    @Test
    void skipsEarlierAndCreditOrdersAndIsolatesFailures() {
        var rows = IntStream.rangeClosed(1, 50).mapToObj(n ->
                new CashPaymentCandidate(n, SINCE, "DD" + n, "WX" + n)).toList();
        var next = new CashPaymentCandidate(51, SINCE, "DD51", "WX51");
        when(finance.pendingCash(SINCE, null, 50)).thenReturn(rows).thenReturn(List.of());
        when(finance.pendingCash(SINCE, rows.getLast(), 50)).thenReturn(List.of(next));
        var pending = released("DD6", OrderSettlementMode.CASH, SINCE);
        when(pending.workflowStatus()).thenReturn(com.rigour.mall.trade.api.OrderWorkflowStatus.PENDING_PAY);
        when(pending.paymentStage()).thenReturn(OrderPaymentStage.WAITING);
        var batch = List.of(pending,
                released("DD1", OrderSettlementMode.CASH, SINCE.minusSeconds(1)),
                released("DD2", OrderSettlementMode.CREDIT, SINCE),
                released("DD3", OrderSettlementMode.CASH, SINCE),
                released("DD4", OrderSettlementMode.CASH, SINCE),
                released("DD5", OrderSettlementMode.CASH, SINCE));
        var last = released("DD51", OrderSettlementMode.CASH, SINCE);
        when(orders.heads(rows.stream().map(CashPaymentCandidate::orderNo).toList())).thenReturn(batch);
        when(orders.heads(List.of("DD51"))).thenReturn(List.of(last));
        when(settlement.settle("DD3", "WX3")).thenThrow(BizException.stateConflict("报价版本失效"));
        when(settlement.settle("DD4", "WX4")).thenThrow(new IllegalStateException("临时故障"));
        var task = new CashPaymentRecovery(finance, orders, settlement, release, closed, "2026-12-16T07:30:00Z");
        task.retry();
        task.retry();
        task.retry();
        verify(finance, times(2)).pendingCash(SINCE, null, 50);
        verify(settlement, never()).settle("DD1", "WX1");
        verify(settlement, never()).settle("DD2", "WX2");
        verify(settlement).settle("DD3", "WX3");
        verify(settlement).settle("DD4", "WX4");
        verify(settlement).settle("DD5", "WX5");
        verify(settlement).settle("DD51", "WX51");
        verify(release).releaseCash("DD6", "WX6");
        verifyNoMoreInteractions(settlement, release);
    }

    @Test
    void reviewsClosedOrdersIndependentlyAndDoesNotReleaseOrSettle() {
        var rows = IntStream.rangeClosed(1, 50)
                .mapToObj(n -> new CashPaymentCandidate(n, SINCE, "DD" + n, "WX" + n)).toList();
        when(closed.pending(SINCE, null, 50)).thenReturn(rows).thenReturn(List.of());
        when(closed.pending(SINCE, rows.getLast(), 50)).thenReturn(List.of());
        org.mockito.Mockito.doThrow(BizException.stateConflict("原支付异常")).when(release).reviewClosedCash("DD1", "WX1");
        var task = new CashPaymentRecovery(finance, orders, settlement, release, closed, "2026-12-16T07:30:00Z");
        task.reviewClosed();
        task.reviewClosed();
        task.reviewClosed();
        verify(closed, times(2)).pending(SINCE, null, 50);
        for (var row : rows) verify(release).reviewClosedCash(row.orderNo(), row.transactionNo());
        verifyNoMoreInteractions(settlement, release, finance);
    }

    private OrderHead released(String number, OrderSettlementMode mode, LocalDateTime createdAt) {
        var order = mock(OrderHead.class);
        when(order.orderNo()).thenReturn(number);
        when(order.settlementMode()).thenReturn(mode);
        when(order.paymentStage()).thenReturn(OrderPaymentStage.RELEASED);
        when(order.createdAt()).thenReturn(createdAt);
        return order;
    }
}
