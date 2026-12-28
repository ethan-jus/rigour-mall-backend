package com.rigour.mall.usecase.trade;

import com.rigour.mall.aftersale.api.OrderAfterSaleRead;
import com.rigour.mall.trade.api.OrderReadLine;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrderReturnedQuantityTest {
    @Test
    void groupsByOrderLineAndKindEvenWhenTheSkuMatches() {
        var source = line(1L, "SALE");
        var rows = List.of(row(1, 1L, "SALE", "COMPLETED", 1),
                row(2, 1L, "SALE", "INSPECTING", 1),
                row(3, 2L, "SALE", "COMPLETED", 1),
                row(4, 1L, "GIFT", "COMPLETED", 1),
                row(5, 1L, "SALE", "CANCELLED", 1),
                row(6, 1L, "SALE", "PENDING_REVIEW", null));
        assertThat(ManageOrderQueries.returnedQty(source, rows)).isEqualTo(2);
        assertThat(ManageOrderQueries.lineStatus(source, rows).name()).isEqualTo("PENDING_AFTER_SALE");
        assertThat(ManageOrderQueries.returnedQty(line(2L, "SALE"), rows)).isOne();
        assertThat(ManageOrderQueries.returnedQty(line(1L, "GIFT"), rows)).isNull();
    }

    @Test
    void cannotInferFromApplicationWithoutEvidenceOrWhenTotalsExceedQuantity() {
        var source = line(1L, "SALE");
        for (Integer quantity : new Integer[] {null, 0, 3}) {
            assertThat(ManageOrderQueries.returnedQty(source, List.of(row(1, 1L, "SALE", "COMPLETED", quantity)))).isNull();
        }
    }

    @Test
    void exchangesUseOnlySignedReplacementQuantitiesWithinTheSameLineAndKind() {
        var source = line(1L, "SALE");
        var rows = List.of(exchange(1, "SALE", "COMPLETED", 1), exchange(1, "GIFT", "COMPLETED", 2),
                exchange(2, "SALE", "COMPLETED", 2), exchange(1, "SALE", "INSPECTING", null),
                row(5, 1L, "SALE", "COMPLETED", 1));
        assertThat(ManageOrderQueries.exchangedQty(source, rows)).isEqualTo(1);
        assertThat(ManageOrderQueries.returnedQty(source, rows)).isEqualTo(1);
        for (Integer qty : new Integer[] {null, 0, 3}) {
            assertThat(ManageOrderQueries.exchangedQty(source, List.of(exchange(1, "SALE", "COMPLETED", qty)))).isNull();
        }
        assertThat(ManageOrderQueries.exchangedQty(source, List.of(exchange(1, "SALE", "COMPLETED", 2),
                exchange(1, "SALE", "COMPLETED", 1)))).isNull();
    }

    private static OrderAfterSaleRead exchange(long item, String kind, String status, Integer signed) {
        return new OrderAfterSaleRead(item, "SH" + item, "EXCHANGE", status, kind, item, 2, null, null, null, null, null, signed);
    }

    private static OrderReadLine line(long id, String kind) {
        var line = mock(OrderReadLine.class);
        when(line.id()).thenReturn(id);
        when(line.itemKind()).thenReturn(kind);
        when(line.quantity()).thenReturn(2);
        when(line.skuCode()).thenReturn("SAME");
        return line;
    }

    private static OrderAfterSaleRead row(long id, Long item, String kind, String status, Integer received) {
        return new OrderAfterSaleRead(id, "SH" + id, "RETURN_REFUND", status, kind, item, 2, null, null, null, received, null, null);
    }
}
