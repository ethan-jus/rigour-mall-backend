package com.rigour.mall.usecase.finance.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReceivableReturnsTest {
    private final OrderAfterSaleReads reads = mock(OrderAfterSaleReads.class);
    private final AfterSaleCases cases = mock(AfterSaleCases.class);
    private final ReceivableReturns returns = new ReceivableReturns(reads, cases);
    private final List<LedgerBalance> rows = List.of(receivable("A"), receivable("B"));
    private final Map<String, OrderHead> orders = Map.of("A", credit(1, "A"), "B", credit(2, "B"));

    @Test
    void onlyLiveReturnsSuspendCollection() {
        for (String stage : List.of("PENDING_REVIEW", "APPROVED", "RETURNING", "INSPECTING")) {
            when(cases.heads("A")).thenReturn(List.of(head("EXCHANGE", stage)));
            assertThat(returns.pending("A")).isFalse();
            when(cases.heads("A")).thenReturn(List.of(head("EXCHANGE", stage), head("RETURN_REFUND", stage)));
            assertThat(returns.pending("A")).isTrue();
        }
        when(cases.heads("A")).thenReturn(List.of(head("RETURN_REFUND", "REJECTED"),
                head("RETURN_REFUND", "CANCELLED"), head("RETURN_REFUND", "COMPLETED")));
        assertThat(returns.pending("A")).isFalse();
    }

    @Test
    void listBatchesPendingOrdersAndTheirItemsRegardlessOfLineCount() {
        var scope = Map.of(1L, "A", 2L, "B");
        when(reads.pendingOrders(scope)).thenReturn(List.of(1L, 2L));
        var pending = List.of("A", "B");
        when(cases.items(pending)).thenReturn(List.of(
                item("A", "RETURN_REFUND", "INSPECTING"), item("A", "EXCHANGE", "PENDING_REVIEW"),
                item("B", "EXCHANGE", "APPROVED"), item("B", "RETURN_REFUND", "REJECTED")));
        assertThat(returns.pending(rows, orders)).containsExactly("A");
        verify(reads).pendingOrders(scope);
        verify(cases).items(pending);
        verify(cases).heads("B");
        verifyNoMoreInteractions(reads, cases);
    }

    @Test
    void missingLegacyItemsAndMixedCasesAreRecheckedBeforePosting() {
        when(reads.pendingOrders(Map.of(1L, "A", 2L, "B"))).thenReturn(List.of(1L, 2L));
        when(cases.items(List.of("A", "B"))).thenReturn(List.of(item("A", "EXCHANGE", "APPROVED")));
        when(cases.heads("A")).thenReturn(List.of(head("EXCHANGE", "APPROVED"), head("RETURN_REFUND", "RETURNING")));
        when(cases.heads("B")).thenReturn(List.of(head("RETURN_REFUND", "PENDING_REVIEW")));
        assertThat(returns.pending(rows, orders)).containsExactlyInAnyOrder("A", "B");
    }

    @Test
    void cashAndSettledBalancesDoNotQueryAfterSales() {
        when(orders.get("A").settlementMode()).thenReturn(OrderSettlementMode.CASH);
        var settled = new LedgerBalance(3L, "AR-B", "B", "CLUB", null, null, BigDecimal.TEN, BigDecimal.TEN,
                BigDecimal.TEN, null, LedgerStatus.PAID, 1L, null, null, null, null, null, null, null, null, true);
        assertThat(returns.pending(List.of(rows.getFirst(), settled), orders)).isEmpty();
        verifyNoInteractions(reads, cases);
    }

    private static AfterSaleCases.Head head(String type, String status) {
        return new AfterSaleCases.Head(1, "SH", "A", "USER", type, "MINI", status, "QA",
                null, 1, null, null, "CLUB");
    }

    private static AfterSaleCases.Item item(String order, String type, String status) {
        return new AfterSaleCases.Item(1, "SH", order, "SHIP", "SALE", 1, "SKU", 2L, 1, 1, 1,
                "DONE", status, type, "MINI", "QA", null, null);
    }

    private static OrderHead credit(long id, String no) {
        var order = mock(OrderHead.class);
        when(order.id()).thenReturn(id);
        when(order.orderNo()).thenReturn(no);
        when(order.settlementMode()).thenReturn(OrderSettlementMode.CREDIT);
        return order;
    }

    private static LedgerBalance receivable(String no) {
        return new LedgerBalance(1L, "AR-" + no, no, "CLUB", null, null, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ZERO,
                null, LedgerStatus.OPEN, 1L, null, null, null, null, null, null, null, null, true);
    }
}
