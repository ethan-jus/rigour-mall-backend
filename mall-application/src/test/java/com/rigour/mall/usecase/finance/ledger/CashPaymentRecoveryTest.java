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
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import com.rigour.mall.usecase.trade.OrderFulfillmentRelease;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class CashPaymentRecoveryTest {
    private static final LocalDateTime SINCE = LocalDateTime.of(2026, 12, 16, 7, 30);
    private final FinanceLedgers finance = mock(FinanceLedgers.class);
    private final TradeOrderReads orders = mock(TradeOrderReads.class);
    private final OrderFulfillmentRelease release = mock(OrderFulfillmentRelease.class);
    private final TradeOrderAdministration administration = mock(TradeOrderAdministration.class);
    private final ClosedCashPaymentMapper closed = mock(ClosedCashPaymentMapper.class);
    private final CashPaymentSettlement settlement = mock(CashPaymentSettlement.class);

    private CashPaymentRecovery recovery() {
        when(administration.cashExpiryCutoff()).thenReturn(SINCE.plusSeconds(2), SINCE.plusSeconds(4));
        return new CashPaymentRecovery(finance, orders, settlement, release, closed, administration, "2026-12-16T07:30:00Z");
    }

    @Test
    void requiresExplicitCutoffWithOffset() {
        assertThatThrownBy(() -> new CashPaymentRecovery(finance, orders, settlement, release, closed, administration, "2026-12-16"))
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
        var task = recovery();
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
        var task = recovery();
        task.reviewClosed();
        task.reviewClosed();
        task.reviewClosed();
        verify(closed, times(2)).pending(SINCE, null, 50);
        for (var row : rows) verify(release).reviewClosedCash(row.orderNo(), row.transactionNo());
        verifyNoMoreInteractions(settlement, release, finance);
    }

    @Test
    void fullPaymentPagesRetryFailuresAndLateBackfillsWithoutChasingNewReceipts() {
        var first = batch(1, SINCE.plusSeconds(1));
        var second = batch(51, SINCE.plusSeconds(2));
        var fresh = batch(101, SINCE.plusSeconds(3));
        var late = new CashPaymentCandidate(151, SINCE, "DD151", "WX151");
        when(finance.pendingCash(SINCE, null, 50)).thenReturn(first).thenReturn(List.of(late, first.getFirst()));
        when(finance.pendingCash(SINCE, first.getLast(), 50)).thenReturn(second);
        when(finance.pendingCash(SINCE, second.getLast(), 50)).thenReturn(fresh);
        var firstOrder = released("DD1", OrderSettlementMode.CASH, SINCE);
        var finalOrder = released("DD100", OrderSettlementMode.CASH, SINCE);
        var lateOrder = released("DD151", OrderSettlementMode.CASH, SINCE);
        when(orders.heads(first.stream().map(CashPaymentCandidate::orderNo).toList())).thenReturn(List.of(firstOrder));
        when(orders.heads(second.stream().map(CashPaymentCandidate::orderNo).toList())).thenReturn(List.of(finalOrder));
        when(orders.heads(List.of("DD151", "DD1"))).thenReturn(List.of(lateOrder, firstOrder));
        when(settlement.settle("DD1", "WX1")).thenThrow(new IllegalStateException("临时失败")).thenReturn(true);
        var task = recovery();
        for (int i = 0; i < 4; i++) {
            task.retry();
        }
        verify(administration).cashExpiryCutoff();
        verify(settlement, times(2)).settle("DD1", "WX1");
        verify(settlement).settle("DD100", "WX100");
        verify(settlement).settle("DD151", "WX151");
        verify(orders, never()).heads(fresh.stream().map(CashPaymentCandidate::orderNo).toList());
        verifyNoMoreInteractions(release, settlement);
    }

    @Test
    void closedReviewDefersNewerRowsAndKeepsItsOwnCursorWhenOtherJobRuns() {
        var first = batch(1, SINCE.plusSeconds(1));
        var second = new ArrayList<>(batch(51, SINCE.plusSeconds(2)));
        var newer = new CashPaymentCandidate(101, SINCE.plusSeconds(3), "DD101", "WX101");
        second.set(49, newer);
        when(closed.pending(SINCE, null, 50)).thenReturn(first).thenReturn(List.of(first.getFirst(), newer));
        when(closed.pending(SINCE, first.getLast(), 50)).thenReturn(second);
        when(finance.pendingCash(SINCE, null, 50)).thenReturn(batch(201, SINCE.plusSeconds(4)));
        org.mockito.Mockito.doThrow(new IllegalStateException("临时失败")).doNothing()
                .when(release).reviewClosedCash("DD1", "WX1");
        var task = recovery();
        task.reviewClosed();
        task.retry();
        task.reviewClosed();
        verify(release).reviewClosedCash("DD99", "WX99");
        verify(release, never()).reviewClosedCash("DD101", "WX101");
        task.reviewClosed();
        verify(administration, times(2)).cashExpiryCutoff();
        verify(release, times(2)).reviewClosedCash("DD1", "WX1");
        verify(release).reviewClosedCash("DD101", "WX101");
        org.mockito.Mockito.verifyNoInteractions(settlement);
    }

    private List<CashPaymentCandidate> batch(int start, LocalDateTime paidAt) {
        return IntStream.range(start, start + 50)
                .mapToObj(id -> new CashPaymentCandidate(id, paidAt, "DD" + id, "WX" + id))
                .toList();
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
