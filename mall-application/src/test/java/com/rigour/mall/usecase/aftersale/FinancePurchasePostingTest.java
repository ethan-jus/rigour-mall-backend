package com.rigour.mall.usecase.aftersale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.aftersale.api.AfterSaleCases.Item;
import com.rigour.mall.supply.api.AfterSaleInventory;
import com.rigour.mall.supply.api.DispatchedGoods;
import com.rigour.mall.trade.api.SignedGoods;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.usecase.finance.returns.AfterSaleSettlement;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FinancePurchasePostingTest {
    private static final String ORDER = "DD77";
    private static final String SALE = "SH77";
    private final TradeOrderAdministration orders = mock(TradeOrderAdministration.class);
    private final AfterSaleCases cases = mock(AfterSaleCases.class);
    private final SignedGoods signed = mock(SignedGoods.class);
    private final DispatchedGoods delivery = mock(DispatchedGoods.class);
    private final AfterSaleInventory inventory = mock(AfterSaleInventory.class);
    private final AfterSaleSettlement settlement = mock(AfterSaleSettlement.class);
    private final AfterSaleData data = new AfterSaleData(cases, signed, delivery);
    private final FinancePurchasePosting posting = new FinancePurchasePosting(orders, data,
            new AfterSaleFulfillment(cases, data, orders, inventory, settlement));

    private Item item(long id, String kind, String progress) {
        return new Item(id, SALE, ORDER, "CK" + id, kind, 100 + id, "same", id, 1, 1,
                "DONE".equals(progress) ? 1 : 0, progress, "INSPECTING", "RETURN_REFUND", "MINI", null, null, null);
    }

    private void prepare(String gift) {
        when(orders.lockOrder(ORDER)).thenReturn(77L);
        when(cases.items(List.of(ORDER))).thenReturn(List.of(
                item(1, "SALE", "DONE"), item(2, "GIFT", gift), item(3, "SALE", "DONE")));
        List<Long> ids = List.of(1L, 3L);
        when(signed.lines(List.of(ORDER))).thenReturn(ids.stream().map(id -> new SignedGoods.Line(
                ORDER, "CK" + id, "QS" + id, id, "SALE", 100 + id, "same", null, null, 1, 1, null)).toList());
        when(delivery.lines(List.of(ORDER))).thenReturn(ids.stream().map(id -> new DispatchedGoods.Line(
                ORDER, "CK" + id, id, "SALE", 100 + id, "same", 1, id, id, "原仓" + id, true, 9)).toList());
        when(cases.events(SALE)).thenReturn(ids.stream().map(id -> new AfterSaleCases.Event(
                10 + id, SALE, "WAREHOUSE_CHECK", 99L, null, null, null, null, id, 1, "QUALIFIED", null)).toList());
    }

    @Test
    void bothSaleWarehousesMustProvideIndependentReceipts() {
        prepare("WAITING");
        when(inventory.receivedItems(anyList())).thenReturn(Set.of(1L));
        assertThat(posting.postMixed(ORDER, SALE)).isTrue();
        verifyNoInteractions(settlement);
        when(inventory.receivedItems(anyList())).thenReturn(Set.of(1L, 3L));
        assertThat(posting.postMixed(ORDER, SALE)).isTrue();
        verify(settlement).settle(ORDER, SALE);
    }

    @Test
    void missingInspectionOrShipmentCannotBeReplacedByTheGift() {
        prepare("WAITING");
        when(inventory.receivedItems(anyList())).thenReturn(Set.of(1L, 3L));
        when(cases.events(SALE)).thenReturn(List.of());
        posting.postMixed(ORDER, SALE);
        prepare("DIFFERENCE");
        when(signed.lines(List.of(ORDER))).thenReturn(List.of());
        posting.postMixed(ORDER, SALE);
        verifyNoInteractions(settlement);
    }

    @Test
    void completedGiftRemainsOnWholeCasePath() {
        prepare("DONE");
        assertThat(posting.postMixed(ORDER, SALE)).isFalse();
        verifyNoInteractions(settlement);
    }
}
