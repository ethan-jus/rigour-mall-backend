package com.rigour.mall.usecase.dashboard;

import static com.rigour.mall.identity.api.StaffPlatform.Scope.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.*;
import com.rigour.mall.usecase.dashboard.Overview.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OverviewQueryTest {
    private final OverviewMapper mapper = mock(OverviewMapper.class);
    private final OverviewQuery query = new OverviewQuery(mapper);
    private final Warehouse warehouse = new Warehouse("21", "41", "总部仓", "HQ", true);

    private static Actor actor(Map<String, Scope> permissions) {
        return new Actor(new Access(1, "staff", "测试", 1, false, List.of(),
                Set.of(41L, 88L), Set.of(41L, 42L), permissions), "");
    }

    private static Pending pending(String id, String kind) {
        return new Pending(id, "21", "TASK1", "ORDER1", kind, "P1", "SKU1", "商品", "类别",
                "件", 6, 5, null, null, null, null);
    }

    @Test
    void overviewAloneNeverGrantsBusinessData() {
        var user = actor(Map.of("overview", SELF, "orders", SELF, "warehouseDetail", SELF));
        var result = query.read(user);
        assertThat(result.orders()).isNull();
        assertThat(result.receipts()).isNull();
        assertThat(result.inventory()).isNull();
        assertThat(result.groups()).isNull();
        assertThatThrownBy(() -> query.detail(user, 21, 5)).isInstanceOf(BizException.class);
        verifyNoInteractions(mapper);
    }

    @Test
    void naturalMonthUsesShanghaiTimeAcrossYearBoundary() {
        var user = actor(Map.of("orders", ALL));
        query.snapshot(user, Instant.parse("2026-12-31T16:00:00Z"));
        verify(mapper).orders(Instant.parse("2026-12-31T16:00:00Z"), Instant.parse("2027-01-31T16:00:00Z"));
        verify(mapper, never()).receipts();
    }

    @Test
    void warehouseScopePreservesSeparateGiftAndSaleLinesWithoutLoadingNationalNumbers() {
        var user = actor(Map.of("warehouseDetail", UNIT));
        var units = Set.of(41L);
        when(mapper.warehouses(units)).thenReturn(List.of(warehouse));
        var sale = pending("126239212850159700", "SALE");
        var gift = pending("126239212850159701", "GIFT");
        when(mapper.pending(units, null, null, false)).thenReturn(List.of(sale, gift));
        var result = query.read(user);
        assertThat(result.groups()).containsExactly(new Group(warehouse, List.of(sale, gift)));
        verify(mapper).shipments(units);
        verify(mapper, never()).inventory(any());
        verify(mapper, never()).orders(any(), any());
    }

    @Test
    void inventoryIncludesOnlyEnabledAuthorizedWarehousesAndKeepsEmptyGroups() {
        var user = actor(Map.of("warehouseDetail", ALL, "products", ALL));
        var units = Set.of(41L,42L);
        var other = new Warehouse("22","42","本地仓","REGIONAL",true);
        when(mapper.warehouses(units)).thenReturn(List.of(warehouse, other));
        when(mapper.pending(units,null,null,false)).thenReturn(List.of(pending("5","SALE")));
        var result = query.read(user);
        assertThat(result.groups().getLast().rows()).isEmpty();
        verify(mapper).inventory(units);
        verify(mapper, never()).published();
    }

    @Test
    void movedOrShippedLineCannotOpenAnotherWarehouseOrLoadOrderDetails() {
        var user = actor(Map.of("warehouseDetail", UNIT, "orders", ALL));
        assertThatThrownBy(() -> query.detail(user, 22, 6)).isInstanceOf(BizException.class)
                .hasMessageContaining("不在本仓");
        verify(mapper).pending(Set.of(41L), 22L, 6L, true);
        verify(mapper, never()).goods(anyLong(), anyBoolean(), anyBoolean());
    }
}
