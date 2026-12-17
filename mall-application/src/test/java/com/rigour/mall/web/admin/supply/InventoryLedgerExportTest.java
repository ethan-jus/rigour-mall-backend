package com.rigour.mall.web.admin.supply;

import com.rigour.mall.catalog.api.SkuDirectory;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Access;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.supply.api.Inventory;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryLedgerExportTest {
    @Test
    void failedSecondBatchDoesNotPublishPartialCsv() {
        var inventory = mock(Inventory.class);
        var staff = mock(StaffPlatform.class);
        var controller = new InventoryController(inventory, mock(SkuDirectory.class), staff,
                null, mock(InventoryProducts.class), null, null);
        var filter = new InventoryLedgerExport(null, null, null, null, null, null, null, null, null, null);
        var units = Set.of(10L);
        var access = new Access(1, "tester", "仓管", 1, false, List.of(), units, units,
                Map.of("warehouseDetail", Scope.UNIT, "warehouseDetail.export", Scope.UNIT));
        var actor = new Actor(access, "127.0.0.1");
        var entry = new Inventory.Entry("1", null, "ADJUST", "TZ1", -1, 0, 0,
                0, 0, 0, Instant.EPOCH, null, null, null, 123L);
        when(inventory.ledgerBatch(units, 11L, filter.query(), null, 500))
                .thenReturn(Collections.nCopies(500, entry));
        when(inventory.ledgerBatch(units, 11L, filter.query(), entry, 500))
                .thenThrow(new IllegalStateException("第二批失败"));
        var response = new MockHttpServletResponse();

        assertThatThrownBy(() -> controller.exportLedger(actor, 11L, filter, response))
                .isInstanceOf(IllegalStateException.class).hasMessage("第二批失败");
        assertThat(response.isCommitted()).isFalse();
        assertThat(response.getContentAsByteArray()).isEmpty();
        assertThat(response.getHeader("Content-Disposition")).isNull();
        verify(staff).record(actor, "仓库管理", "导出库存流水", "11", false);
    }
}
