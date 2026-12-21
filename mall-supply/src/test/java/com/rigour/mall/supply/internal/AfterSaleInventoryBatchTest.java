package com.rigour.mall.supply.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.supply.api.AfterSaleInventory.Line;
import com.rigour.mall.supply.api.DispatchedGoods;
import com.rigour.mall.supply.internal.InventoryMapper.AfterSaleReceipt;
import com.rigour.mall.supply.internal.InventoryMapper.ExchangeEntry;
import java.util.List;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class AfterSaleInventoryBatchTest {
    @Test
    void shippedItemsReadsReceiptsAndMovementsOncePerBatch() {
        var db = mock(InventoryMapper.class);
        var inventory = new DatabaseAfterSaleInventory(null, db, null, null, null);
        assertThat(inventory.shippedItems(List.of())).isEmpty();
        verifyNoInteractions(db);

        var delivery = new DispatchedGoods.Line("DD1", "PS1", 1, "SALE", 1, "A", 501, 3, 4, "测试仓", true, 5);
        var lines = LongStream.rangeClosed(1, 501).mapToObj(id -> new Line("SH" + id, id, delivery, 1)).toList();
        when(db.afterSaleReceipts(anyList())).thenAnswer(call -> {
            List<Line> batch = call.getArgument(0);
            return batch.stream().filter(line -> line.itemId() != 2)
                    .map(line -> new AfterSaleReceipt(line.afterSaleNo(), line.itemId(), 3, 5, 1, true)).toList();
        });
        when(db.exchangeEntries(anyList())).thenAnswer(call -> {
            List<String> numbers = call.getArgument(0);
            return numbers.stream().flatMap(no -> Stream.of(
                    new ExchangeEntry(no, 10, 9, 3, 5, 6L, null, 1, false, true),
                    new ExchangeEntry(no, 11, 10, 3, 5, 6L, null, -1, true, true))).toList();
        });

        assertThat(inventory.shippedItems(lines)).hasSize(500).contains(1L, 500L, 501L).doesNotContain(2L);
        verify(db, times(2)).afterSaleReceipts(anyList());
        verify(db, times(2)).exchangeEntries(anyList());
        verifyNoMoreInteractions(db);
    }
}
