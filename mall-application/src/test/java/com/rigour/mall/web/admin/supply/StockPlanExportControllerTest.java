package com.rigour.mall.web.admin.supply;

import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.supply.api.StockPlans.Detail;
import com.rigour.mall.supply.api.StockPlans.Item;
import com.rigour.mall.supply.api.StockPlans.PlanSummary;
import com.rigour.mall.usecase.supply.StockPlanWorkflow;
import com.rigour.mall.web.admin.supply.StockPlanController.Search;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StockPlanExportControllerTest {
    private final StockPlanWorkflow workflow = mock(StockPlanWorkflow.class);
    private final StockPlanExportController controller =
            new StockPlanExportController(workflow, mock(StaffPlatform.class));
    private final PlanSummary plan = mock(PlanSummary.class);

    @Test
    void failedSecondBatchDoesNotPublishPartialWorkbook() {
        var search = new Search(null, null, null, null, null, null, null);
        var response = new MockHttpServletResponse();
        when(plan.id()).thenReturn("31");
        when(plan.status()).thenReturn("PENDING_REVIEW");
        when(workflow.exportBatch(null, false, search.filter(), null)).thenReturn(Collections.nCopies(200, plan));
        when(workflow.exportBatch(null, false, search.filter(), 31L)).thenThrow(new IllegalStateException("第二批失败"));

        assertThatThrownBy(() -> controller.plans(null, search, response))
                .isInstanceOf(IllegalStateException.class).hasMessage("第二批失败");
        assertThat(response.isCommitted()).isFalse();
        assertThat(response.getContentAsByteArray()).isEmpty();
        assertThat(response.getHeader("Content-Disposition")).isNull();
    }

    @Test
    void stoppedPlanUsesTheSameStatusAsTheList() throws IOException {
        var search = new Search(null, null, null, null, null, null, null);
        var response = new MockHttpServletResponse();
        when(plan.id()).thenReturn("31");
        when(plan.status()).thenReturn("CLOSED");
        when(workflow.exportBatch(null, false, search.filter(), null)).thenReturn(List.of(plan));
        controller.plans(null, search, response);
        try (var book = WorkbookFactory.create(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            assertThat(book.getSheetAt(0).getRow(1).getCell(4).getStringCellValue()).isEqualTo("已停止");
        }
    }

    @Test
    void missingHistoricalDateLeavesAnEmptyColumnInBothFormats() throws IOException {
        var item = mock(Item.class);
        when(item.exportable()).thenReturn(true);
        when(item.receivingWarehouseName()).thenReturn("W1");
        when(plan.planNo()).thenReturn("BH1");
        var detail = new Detail(plan, List.of(item), List.of(), List.of(), List.of(), List.of(), List.of());
        when(workflow.export(null, 1L)).thenReturn(detail);
        var csv = new MockHttpServletResponse();
        controller.approved(null, 1L, null, null, "csv", csv);
        assertThat(csv.getContentAsString()).contains("\"\",\"W1\"");

        var excel = new MockHttpServletResponse();
        controller.approved(null, 1L, null, null, "xlsx", excel);
        try (var book = WorkbookFactory.create(new ByteArrayInputStream(excel.getContentAsByteArray()))) {
            var row = book.getSheetAt(0).getRow(1);
            assertThat(row.getCell(12).getStringCellValue()).isEmpty();
            assertThat(row.getCell(13).getStringCellValue()).isEqualTo("W1");
        }
    }
}
