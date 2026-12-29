package com.rigour.mall.usecase.supply;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Access;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.supply.api.Logistics;
import com.rigour.mall.supply.api.WarehouseFulfillment;
import com.rigour.mall.supply.api.WarehouseFulfillment.FulfillmentTask;
import com.rigour.mall.supply.api.WarehouseFulfillment.TradeReceiptStatus;
import com.rigour.mall.trade.api.TradeOrderAcceptances;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class CustomerShipmentsTest {
    @ParameterizedTest
    @CsvSource({"false,true,ACCEPTED", "true,true,EXCEPTION", "false,false,EXCEPTION"})
    void tradeReceiptOnlyBlocksItsOwnBatch(boolean discrepancy, boolean details, TradeReceiptStatus expected) {
        var warehouse = mock(WarehouseFulfillment.class);
        var reads = mock(TradeOrderReads.class);
        var workflow = new CustomerShipments(warehouse, mock(TradeOrderAdministration.class), Optional.empty(),
                mock(StaffPlatform.class), reads, Optional.of(mock(TradeOrderAcceptances.class)),
                mock(CustomerAcceptanceFiles.class), mock(Logistics.class));
        var units = Set.of(7L);
        var actor = new Actor(new Access(5, "operator", "仓管", 1, false, List.of(), units, units,
                Map.of("warehouseDetail", Scope.UNIT, "warehouseDetail.accept", Scope.UNIT)), "127.0.0.1");
        var access = new WarehouseFulfillment.Access(units, Set.of(), units, false, true);
        var filter = new WarehouseFulfillment.TaskFilter(null, null, null, "SHIPPED");
        var tasks = List.of(shipped("PS1"), shipped("PS2"));
        when(warehouse.tasks(access, 10, filter, 1, 20)).thenReturn(PageResponse.of(tasks, 2, 1, 20));
        when(reads.deliveryReceipts(List.of("DD1"))).thenReturn(List.of(
                new TradeOrderReads.DeliveryReceipt("DD1", "PS1", "QS1", null, discrepancy, details)));

        var result = workflow.tasks(actor, 10, filter, 1, 20).items();
        assertThat(result.getFirst().tradeReceiptStatus()).isEqualTo(expected);
        assertThat(result.getFirst().canAccept()).isFalse();
        assertThat(result.getFirst().acceptanceNo()).isNull();
        assertThat(result.getLast()).isEqualTo(tasks.getLast());
    }

    private FulfillmentTask shipped(String shipment) {
        return new FulfillmentTask("CK" + shipment, "DD1", 1, "SHIPPED", false, null, List.of(), shipment,
                null, null, Instant.now(), true, null, null, null, List.of(), null);
    }

    @Test
    void noTradeWriterMeansNoShipmentOrAudit() {
        var warehouse = mock(WarehouseFulfillment.class);
        var orders = mock(TradeOrderAdministration.class);
        var staff = mock(StaffPlatform.class);
        var reads = mock(TradeOrderReads.class);
        var files = mock(CustomerAcceptanceFiles.class);
        var workflow = new CustomerShipments(warehouse, orders, Optional.empty(), staff, reads, Optional.empty(),
                files, mock(Logistics.class));
        var units = Set.of(7L);
        var actor = new Actor(new Access(5, "operator", "仓管", 1, false, List.of(), units, units,
                Map.of("warehouseDetail", Scope.UNIT, "warehouseDetail.ship", Scope.UNIT,
                        "warehouseDetail.accept", Scope.UNIT)), "127.0.0.1");
        when(warehouse.orderNo(units, 10, "CK1")).thenReturn("DD1");
        var form = new WarehouseFulfillment.Dispatch("key", 1, "模拟物流", "SIM", null);
        assertThatThrownBy(() -> workflow.ship(actor, 10, "CK1", form))
                .isInstanceOf(BizException.class).hasMessageContaining("交易实发接口尚未接入");
        verify(warehouse).orderNo(units, 10, "CK1");
        verifyNoMoreInteractions(warehouse);
        when(warehouse.orderNo(units, 10, "CK2")).thenReturn("DD2");
        var receipt = new WarehouseFulfillment.AcceptanceForm("key", 2, "PS2", Instant.now(),
                List.of("key"), List.of(new WarehouseFulfillment.Counted("SALE", 1, 2, 0)));
        assertThatThrownBy(() -> workflow.accept(actor, 10, "CK2", receipt))
                .isInstanceOf(BizException.class).hasMessageContaining("交易签收接口尚未接入");
        verify(warehouse).orderNo(units, 10, "CK2");
        verifyNoMoreInteractions(warehouse);
        verifyNoInteractions(orders, reads, staff, files);
    }
}
