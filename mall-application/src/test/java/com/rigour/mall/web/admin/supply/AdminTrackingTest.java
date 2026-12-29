package com.rigour.mall.web.admin.supply;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Access;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.supply.api.Logistics;
import com.rigour.mall.supply.api.Logistics.Kind;
import com.rigour.mall.supply.api.Logistics.Parcel;
import com.rigour.mall.supply.api.StockPlans;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleForms;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
import com.rigour.mall.usecase.aftersale.AfterSaleView;
import com.rigour.mall.usecase.supply.StockPlanWorkflow;
import com.rigour.mall.usecase.supply.TrackingAccess;
import com.rigour.mall.usecase.trade.ManageOrderQueries;
import jakarta.validation.Validation;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AdminTrackingTest {
    private final Logistics db = mock(Logistics.class);
    private final StockPlanWorkflow plans = mock(StockPlanWorkflow.class);
    private final AfterSaleQueries sales = mock(AfterSaleQueries.class);
    private final TradeOrderReads trade = mock();
    private final TrackingAccess access = new TrackingAccess(db, mock(ManageOrderQueries.class), plans, sales, trade);
    private final AdminTrackingController controller = new AdminTrackingController(access, db);
    private final Actor actor = new Actor(new Access(8, "test", "测试", 1, false, List.of(), Set.of(2L),
            Set.of(2L, 3L), Map.of("warehouseDetail", Scope.UNIT, "arrivals", Scope.UNIT,
            "warehouseDetail.afterSale", Scope.UNIT)), "127.0.0.1");
    private final Logistics.Trace trace = new Logistics.Trace("ACTIVE", null, null, null, List.of(), null);

    @Test
    void optionalShippingTailPreservesLeadingZeroAndRejectsMalformedValues() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            for (var type : List.of(FulfillmentController.Body.class, InventoryController.Transfer.class,
                    StockPlanController.Shipment.class, AfterSaleForms.Return.class, AfterSaleForms.Ship.class)) {
                assertThat(validator.validateValue(type, "phoneTail", null)).isEmpty();
                assertThat(validator.validateValue(type, "phoneTail", "0123")).isEmpty();
                for (String invalid : List.of("", "012", "01234", "12a3", " 123")) {
                    assertThat(validator.validateValue(type, "phoneTail", invalid)).isNotEmpty();
                }
            }
        }
    }

    @Test
    void progressUsesOnlyThisBatchEvenWhenWholeOrderCompleted() {
        var parcel = new Parcel(Kind.CUSTOMER, "PS1", 0);
        var now = LocalDateTime.of(2026, 1, 1, 0, 0);
        when(db.shipment("PS1")).thenReturn(new Logistics.Shipment("D1", "SHIPPED", now));
        var head = mock(OrderHead.class);
        when(head.completedAt()).thenReturn(now);
        when(trade.find("D1")).thenReturn(head);
        when(trade.deliveryReceipts(List.of("D1"))).thenReturn(List.of(
                new TradeOrderReads.DeliveryReceipt("D1", "PS2", "R", now, false, true)));
        assertThat(access.progress(parcel).acceptedAt()).isNull();
        assertThat(access.progress(parcel).completedAt()).isNotNull();
        when(trade.deliveryReceipts(List.of("D1"))).thenReturn(List.of(
                new TradeOrderReads.DeliveryReceipt("D1", "PS1", "R", now, false, true)));
        assertThat(access.progress(parcel).acceptedAt()).isNotNull();
        assertThat(access.progress(parcel).needsCheck()).isFalse();
    }

    @Test
    void warehouseGetAndRefreshApplyTheSameUnitIntersection() {
        var parcel = new Parcel(Kind.TRANSFER, "DB1", 0);
        when(db.visibleAtWarehouse(parcel, Set.of(2L))).thenReturn(true);
        when(db.trace(parcel)).thenReturn(trace);
        when(db.refresh(parcel)).thenReturn(trace);
        controller.trace(actor, Kind.TRANSFER, "DB1", null, null, null, false, 0);
        controller.refresh(actor, Kind.TRANSFER, "DB1", null, null, null, false, 0, null);
        assertThatThrownBy(() -> controller.refresh(actor, Kind.TRANSFER, "DB2", null, null, null, false, 0, null))
                .isInstanceOf(BizException.class);
        verify(db, times(1)).refresh(any());
        var correction = new AdminTrackingController.PhoneCorrection("0123");
        assertThatThrownBy(() -> controller.refresh(actor, Kind.TRANSFER, "DB2", null, null, null,
                false, 0, correction)).isInstanceOf(BizException.class);
        verify(db, never()).correctPhone(any(), any());
        when(db.correctPhone(parcel, "0123")).thenReturn(trace);
        controller.refresh(actor, Kind.TRANSFER, "DB1", null, null, null, false, 0, correction);
        verify(db).correctPhone(parcel, "0123");
    }

    @Test
    void purchaseCannotSwitchToAnotherPlanOrPermission() {
        var detail = mock(StockPlans.Detail.class);
        var delivery = mock(StockPlans.Delivery.class);
        when(delivery.deliveryNo()).thenReturn("FH1");
        when(detail.deliveries()).thenReturn(List.of(delivery));
        when(plans.detail(actor, true, 9)).thenReturn(detail);
        when(db.trace(new Parcel(Kind.PURCHASE, "FH1", 0))).thenReturn(trace);
        controller.trace(actor, Kind.PURCHASE, "FH1", null, null, 9L, true, 0);
        assertThatThrownBy(() -> controller.refresh(actor, Kind.PURCHASE, "FH2", null, null, 9L, true, 0, null))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> controller.refresh(actor, Kind.PURCHASE, "FH1", null, null, 9L, false, 0, null))
                .isInstanceOf(BizException.class);
        verify(db, never()).refresh(any());
    }

    @Test
    void reshipmentRequiresExactVisibleHistoryEntry() {
        var detail = mock(AfterSaleView.class);
        var entry = new AfterSaleView.Entry("EXCHANGE_SHIP", 5L, null, null, null, null, null,
                "EXPRESS", "顺丰", "SF123456", List.of());
        when(detail.history()).thenReturn(List.of(entry));
        when(sales.detail(AfterSaleAccess.admin(actor, 7L), "DD1", "SH1")).thenReturn(detail);
        when(db.trace(new Parcel(Kind.EXCHANGE_SHIP, "SH1", 5))).thenReturn(trace);
        controller.trace(actor, Kind.EXCHANGE_SHIP, "SH1", "DD1", 7L, null, false, 5);
        assertThatThrownBy(() -> controller.refresh(actor, Kind.EXCHANGE_SHIP, "SH1", "DD1", 7L, null, false, 6, null))
                .isInstanceOf(BizException.class);
        verify(db, never()).refresh(any());
    }
}
