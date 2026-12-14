package com.rigour.mall.usecase.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.dto.Actions;
import com.rigour.mall.catalog.api.dto.Filters;
import com.rigour.mall.catalog.api.dto.Listing;
import com.rigour.mall.catalog.api.dto.ListingPage;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;

class CatalogListingExportTest {
    private static final Actions READ_ONLY = new Actions(false, false, false);
    private static final List<Listing> FIRST_PAGE = IntStream.rangeClosed(1, 100)
            .mapToObj(number -> listing(number, number == 1 ? ListingStatus.OFF_SHELF
                    : number == 2 ? ListingStatus.ON_SALE : ListingStatus.PENDING)).toList();

    private final ListingCatalog catalog = mock(ListingCatalog.class);
    private final ListingOperations operations = mock(ListingOperations.class);
    private final ListingExports exports = new ListingExports(catalog, operations);

    @Test
    void writesAllPagesInPrototypeOrderAndPreservesExcelCellTypes() throws Exception {
        var finalPage = List.of(listing(101, ListingStatus.PENDING));
        seedPage(1, FIRST_PAGE);
        seedPage(2, finalPage);
        when(operations.metrics(FIRST_PAGE)).thenReturn(Map.of(
                "SKU-1", new ListingOperationalData("SKU-1", "S-1", "+供应商",
                        new BigDecimal("45.50"), 17L, false, 9_000_000_000_000_001L)));

        var output = new ByteArrayOutputStream();
        try (var file = exports.prepare(READ_ONLY)) {
            assertThat(file.rowCount()).isEqualTo(101);
            file.writeTo(output);
        }

        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(output.toByteArray()))) {
            var sheet = workbook.getSheet("在售商品");
            var header = sheet.getRow(0);
            assertThat(IntStream.range(0, header.getLastCellNum())
                    .mapToObj(index -> header.getCell(index).getStringCellValue()).toList())
                    .containsExactly("商品名称", "品类", "售卖价格", "成本价", "单位",
                            "供应商名称", "库存", "累计销量", "商品状态", "发布状态");
            assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(102);
            var first = sheet.getRow(1);
            assertThat(first.getCell(0).getCellType()).isEqualTo(CellType.STRING);
            assertThat(first.getCell(0).getStringCellValue()).isEqualTo("=原始主档名");
            assertThat(first.getCell(2).getNumericCellValue()).isEqualTo(75.25);
            assertThat(first.getCell(3).getNumericCellValue()).isEqualTo(45.50);
            assertThat(first.getCell(4).getStringCellValue()).isEqualTo("卷");
            assertThat(first.getCell(5).getStringCellValue()).isEqualTo("+供应商");
            assertThat(first.getCell(6).getNumericCellValue()).isEqualTo(17);
            assertThat(first.getCell(7).getStringCellValue()).isEqualTo("9000000000000001");
            assertThat(first.getCell(8).getStringCellValue()).isEqualTo("停售");
            assertThat(first.getCell(9).getStringCellValue()).isEqualTo("否");
            var published = sheet.getRow(2);
            assertThat(published.getCell(3).getCellType()).isEqualTo(CellType.BLANK);
            assertThat(published.getCell(6).getCellType()).isEqualTo(CellType.BLANK);
            assertThat(published.getCell(7).getNumericCellValue()).isZero();
            assertThat(published.getCell(8).getStringCellValue()).isEqualTo("在售");
            assertThat(published.getCell(9).getStringCellValue()).isEqualTo("是");
            assertThat(sheet.getRow(101).getCell(0).getStringCellValue()).isEqualTo("真实商品 101");
        }
        verify(operations).metrics(FIRST_PAGE);
        verify(operations).metrics(finalPage);
    }

    @Test
    void rejectsConcurrentPageDriftBeforeReturningAPartialWorkbook() {
        seedPage(1, FIRST_PAGE);
        seedPage(2, List.of(FIRST_PAGE.getFirst()));

        assertThatThrownBy(() -> exports.prepare(READ_ONLY))
                .isInstanceOfSatisfying(BizException.class, failure ->
                        assertThat(failure.errorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));
    }

    private void seedPage(int page, List<Listing> items) {
        when(catalog.list(new Filters(null, null, null, null, page, 100), READ_ONLY))
                .thenReturn(new ListingPage(items, 101, page, 100, null));
    }

    private static Listing listing(int id, ListingStatus status) {
        return new Listing("SAL-" + id, "PRODUCT-" + id, "SKU-" + id,
                id == 1 ? "=原始主档名" : "真实商品 " + id, "CAT", "台布", "蓝色", "卷",
                new BigDecimal("75.25"), SaleUnitMode.CASE, 6, 6, 8, 1, status,
                "描述", null, List.of(), 1, null, null, null, List.of());
    }
}
