package com.rigour.mall.usecase.finance.returns;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.usecase.aftersale.AfterSaleForms;
import com.rigour.mall.usecase.trade.AdminOrderIdempotency.OrderOperation;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReturnPostingTasksTest {
    private final AfterSaleCases cases = mock(AfterSaleCases.class);
    private final OrderReturns accounts = mock(OrderReturns.class);
    private final ReturnPostingTasks tasks = new ReturnPostingTasks(cases, accounts, mock(SalesReturns.class), new IdGenerator(1));
    private final OrderOperation check = new OrderOperation(
            "AF_WAREHOUSE_CHECK_STAFF", "DD77", new AfterSaleForms.Result("SH77"));

    private AfterSaleCases.Item item(long id, String kind, String progress) {
        return new AfterSaleCases.Item(id, "SH77", "DD77", "CK" + id, kind, 100 + id, "sku", id, 1, 1,
                "DONE".equals(progress) ? 1 : 0, progress, "INSPECTING", "RETURN_REFUND", "MINI", null, null, null);
    }

    @Test
    void missingOrDisputedPurchaseAndGiftOnlyDoNotStartSettlement() {
        var gift = item(3, "GIFT", "DONE");
        for (var progress : List.of("WAITING", "DIFFERENCE")) {
            when(cases.items(List.of("DD77"))).thenReturn(List.of(item(1, "SALE", "DONE"), item(2, "SALE", progress), gift));
            assertThat(tasks.record(check)).isNull();
        }
        when(cases.items(List.of("DD77"))).thenReturn(List.of(gift));
        assertThat(tasks.record(check)).isNull();
        verifyNoInteractions(accounts);
    }

    @Test
    void uncollectedGiftDoesNotBlockTheLastPurchase() {
        when(cases.items(List.of("DD77"))).thenReturn(List.of(item(1, "SALE", "DONE"), item(2, "GIFT", "WAITING")));
        when(accounts.enqueue(anyLong(), eq("DD77"), eq("SH77"))).thenReturn(1);
        assertThat(tasks.record(check)).isEqualTo(new ReturnPostingTasks.PurchasedReceived("DD77", "SH77"));
    }

    @Test
    void receiptAfterPostingNeverCreatesAnotherTask() {
        when(cases.items(List.of("DD77"))).thenReturn(List.of(item(1, "SALE", "DONE"), item(2, "GIFT", "DONE")));
        when(accounts.postingExists("DD77", "SH77")).thenReturn(true);
        assertThat(tasks.record(check)).isNull();
        verify(accounts, never()).enqueue(anyLong(), eq("DD77"), eq("SH77"));
    }
}
