package com.rigour.mall.usecase.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.dto.Actions;
import com.rigour.mall.catalog.api.dto.Filters;
import com.rigour.mall.catalog.api.dto.Listing;
import com.rigour.mall.catalog.api.dto.ListingImportSkuResolution;
import com.rigour.mall.catalog.api.dto.ListingPage;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CatalogListingExportTest {
    private static final Actions READ_ONLY = new Actions(false, false, false);
    private static final List<Listing> FIRST_PAGE = IntStream.rangeClosed(1, 100)
            .mapToObj(number -> listing(number, number == 1 ? ListingStatus.OFF_SHELF
                    : number == 2 ? ListingStatus.ON_SALE : ListingStatus.PENDING)).toList();

    private final ListingCatalog catalog = mock(ListingCatalog.class);
    private final ListingOperations operations = mock(ListingOperations.class);
    private final SystemDictionaries dictionaries = mock(SystemDictionaries.class);
    private final ListingExports exports = new ListingExports(catalog, operations, dictionaries);

    @Test
    void writesAllPagesInPrototypeOrderAndPreservesExcelCellTypes() throws Exception {
        var finalPage = List.of(listing(101, ListingStatus.PENDING));
        seedPage(1, FIRST_PAGE);
        seedPage(2, finalPage);
        when(dictionaries.listingLabels()).thenReturn(Map.of(
                "product_unit", Map.of("卷", "标准卷"),
                "catalog_listing_status", Map.of("ON_SALE", "上架中", "OFF_SHELF", "暂停销售"),
                "catalog_listing_publishing_status", Map.of("PUBLISHED", "已公开", "UNPUBLISHED", "未公开")));
        when(operations.metrics(FIRST_PAGE)).thenReturn(Map.of(
                "SKU-1", new ListingOperationalData("SKU-1", "S-1", "+供应商",
                        new BigDecimal("45.50"), 17L, false, 9_000_000_000_000_001L, 12L)));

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
            var style = header.getCell(0).getCellStyle();
            assertThat(style.getAlignment()).isEqualTo(HorizontalAlignment.CENTER);
            assertThat(style.getFillForegroundColorColor()).isInstanceOfSatisfying(XSSFColor.class,
                    color -> assertThat(HexFormat.of().formatHex(color.getRGB())).isEqualTo("efe9ff"));
            assertThat(workbook.getFontAt(style.getFontIndex()).getBold()).isTrue();
            assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(102);
            var first = sheet.getRow(1);
            assertThat(first.getLastCellNum()).isEqualTo((short) 10);
            assertThat(first.getCell(0).getCellComment().getString().getString()).contains("SKU-1", "蓝色");
            assertThat(sheet.getRow(101).getCell(0).getCellComment().getString().getString()).contains("SKU-101", "蓝色");
            for (var cell : first) {
                assertThat(cell.getCellStyle().getBorderBottom()).isEqualTo(BorderStyle.THIN);
            }
            assertThat(first.getCell(2).getCellStyle().getDataFormatString()).isEqualTo("0.00");
            assertThat(first.getCell(3).getCellStyle().getDataFormatString()).isEqualTo("0.00");
            assertThat(first.getCell(0).getCellType()).isEqualTo(CellType.STRING);
            assertThat(first.getCell(0).getStringCellValue()).isEqualTo("=原始主档名");
            assertThat(first.getCell(2).getNumericCellValue()).isEqualTo(75.25);
            assertThat(first.getCell(3).getNumericCellValue()).isEqualTo(45.50);
            assertThat(first.getCell(4).getStringCellValue()).isEqualTo("标准卷");
            assertThat(first.getCell(5).getStringCellValue()).isEqualTo("+供应商");
            assertThat(first.getCell(6).getNumericCellValue()).isEqualTo(17);
            assertThat(first.getCell(7).getStringCellValue()).isEqualTo("9000000000000001");
            assertThat(first.getCell(8).getStringCellValue()).isEqualTo("暂停销售");
            assertThat(first.getCell(9).getStringCellValue()).isEqualTo("未公开");
            var published = sheet.getRow(2);
            assertThat(published.getCell(0).getStringCellValue()).isEqualTo("SKU-2");
            assertThat(published.getCell(0).getCellComment().getString().getString()).contains("真实商品 2", "SKU-2");
            assertThat(sheet.getRow(3).getCell(0).getStringCellValue()).isEqualTo("SKU:SKU-3");
            assertThat(published.getCell(3).getCellType()).isEqualTo(CellType.BLANK);
            assertThat(published.getCell(6).getCellType()).isEqualTo(CellType.BLANK);
            assertThat(published.getCell(7).getNumericCellValue()).isZero();
            assertThat(published.getCell(8).getStringCellValue()).isEqualTo("上架中");
            assertThat(published.getCell(9).getStringCellValue()).isEqualTo("已公开");
            assertThat(sheet.getRow(101).getCell(0).getStringCellValue()).isEqualTo("真实商品 101");
            assertThat(sheet.getRow(101).getCell(8).getStringCellValue()).isEqualTo("—");
        }
        verify(dictionaries).listingLabels();
        verify(operations).metrics(FIRST_PAGE);
        verify(operations).metrics(finalPage);

        var rows = new ListingWorkbook(dictionaries).read("导出.xlsx", output.toByteArray());
        assertThat(rows.getFirst().patch().status()).isEqualTo(ListingStatus.OFF_SHELF);
        assertThat(rows.getFirst().patch().published()).isFalse();
        assertThat(rows.getFirst().patch().saleUnitMode()).isNull();
        assertThat(rows.get(1).patch().status()).isEqualTo(ListingStatus.ON_SALE);
        assertThat(rows.get(1).patch().published()).isTrue();
        assertThat(rows.getLast().error()).contains("商品状态无法识别");
    }

    @Test
    void rejectsAmbiguousLabelsWithoutChangingOtherRowsOrTheOriginalTemplate() throws Exception {
        var reader = new ListingWorkbook(dictionaries);
        var data = new ByteArrayOutputStream();
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(reader.template()))) {
            var sheet = workbook.getSheetAt(0);
            for (int index = 2; index < 6; index++) {
                sheet.createRow(index).createCell(0).setCellValue("SKU-" + index);
            }
            sheet.getRow(2).createCell(8).setCellValue("不可售");
            sheet.getRow(3).createCell(9).setCellValue("是");
            sheet.getRow(4).createCell(8).setCellValue("停售");
            sheet.getRow(4).createCell(9).setCellValue(false);
            sheet.getRow(5).createCell(8).setCellValue("ON_SALE");
            sheet.getRow(5).createCell(9).setCellValue("已发布");
            workbook.write(data);
        }
        when(dictionaries.listingLabels()).thenReturn(Map.of(
                "catalog_listing_status", Map.of("PENDING", "不可售", "OFF_SHELF", "不可售"),
                "catalog_listing_publishing_status", Map.of("UNPUBLISHED", "是", "PUBLISHED", "已发布")));
        var rows = reader.read("原模板.xls", data.toByteArray());
        assertThat(rows).hasSize(4);
        assertThat(rows.getFirst().error()).contains("商品状态名称存在歧义");
        assertThat(rows.get(1).error()).contains("发布状态名称存在歧义");
        assertThat(rows.get(2).patch().status()).isEqualTo(ListingStatus.OFF_SHELF);
        assertThat(rows.get(2).patch().published()).isFalse();
        assertThat(rows.get(3).patch().status()).isEqualTo(ListingStatus.ON_SALE);
        assertThat(rows.get(3).patch().published()).isTrue();
        verify(dictionaries, times(2)).listingLabels();
    }

    @Test
    void templateAndImportUseDictionaryNamesAndRejectAmbiguousUnitConversions() throws Exception {
        when(dictionaries.listingLabels()).thenReturn(Map.of(
                "product_unit", Map.of("卷", "标准卷", "盒", "整盒"),
                "catalog_listing_unit_mode", Map.of("SINGLE", "整盒", "CASE", "每箱"),
                "catalog_listing_status", Map.of("ON_SALE", "正在售卖", "PENDING", "等待发布"),
                "catalog_listing_publishing_status", Map.of("PUBLISHED", "公开展示", "UNPUBLISHED", "未展示")));
        var reader = new ListingWorkbook(dictionaries);
        var data = new ByteArrayOutputStream();
        try (var book = WorkbookFactory.create(new ByteArrayInputStream(reader.template()))) {
            var sheet = book.getSheetAt(0);
            var example = sheet.getRow(1);
            assertThat(example.getCell(4).getStringCellValue()).isEqualTo("标准卷");
            assertThat(example.getCell(8).getStringCellValue()).isEqualTo("等待发布");
            assertThat(example.getCell(9).getStringCellValue()).isEqualTo("未展示");
            var box = sheet.createRow(2);
            box.createCell(0).setCellValue("SKU-A");
            box.createCell(4).setCellValue("每箱");
            box.createCell(8).setCellValue("正在售卖");
            box.createCell(9).setCellValue("公开展示");
            var conflict = sheet.createRow(3);
            conflict.createCell(0).setCellValue("SKU-B");
            conflict.createCell(4).setCellValue("整盒");
            book.write(data);
        }
        var rows = reader.read("改名.xls", data.toByteArray());
        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst().patch().saleUnitMode()).isEqualTo(SaleUnitMode.CASE);
        assertThat(rows.getFirst().patch().status()).isEqualTo(ListingStatus.ON_SALE);
        assertThat(rows.getFirst().patch().published()).isTrue();
        assertThat(rows.getLast().error()).contains("重名");
        verify(dictionaries, times(2)).listingLabels();
    }

    @Test
    void missingDictionaryLabelsStayVisibleAndOldBooleanWorkbooksRemainReadable() throws Exception {
        when(dictionaries.listingLabels()).thenReturn(Map.of());
        var reader = new ListingWorkbook(dictionaries);
        var output = new ByteArrayOutputStream();
        try (var book = WorkbookFactory.create(new ByteArrayInputStream(reader.template()))) {
            var sheet = book.getSheetAt(0);
            var example = sheet.getRow(1);
            assertThat(example.getCell(8).getStringCellValue()).isEqualTo("—");
            assertThat(example.getCell(9).getStringCellValue()).isEqualTo("—");

            // 旧模板示例使用状态码和布尔值，仍按首列标识跳过，只处理实际填写的两行。
            example.getCell(8).setCellValue("ON_SALE");
            example.getCell(9).setCellValue(true);
            var published = sheet.createRow(2);
            published.createCell(0).setCellValue("SKU-A");
            published.createCell(8).setCellValue("在售");
            published.createCell(9).setCellValue(true);
            var stopped = sheet.createRow(3);
            stopped.createCell(0).setCellValue("SKU-B");
            stopped.createCell(8).setCellValue("OFF_SHELF");
            stopped.createCell(9).setCellValue(false);
            book.write(output);
        }
        var rows = reader.read("旧模板.xls", output.toByteArray());
        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst().patch().status()).isEqualTo(ListingStatus.ON_SALE);
        assertThat(rows.getFirst().patch().published()).isTrue();
        assertThat(rows.getLast().patch().status()).isEqualTo(ListingStatus.OFF_SHELF);
        assertThat(rows.getLast().patch().published()).isFalse();
    }

    @ParameterizedTest(name = "{0} 导入 {1} 个非空数据行")
    @CsvSource({"xls,500", "xls,501", "xlsx,500", "xlsx,501"})
    void limitsExcelImportsToFiveHundredDataRows(String extension, int count) throws Exception {
        var output = new ByteArrayOutputStream();
        try (var book = WorkbookFactory.create("xlsx".equals(extension))) {
            var sheet = book.createSheet("在售商品");
            var header = sheet.createRow(0);
            for (int column = 0; column < ListingWorkbook.TEMPLATE_COLUMNS.size(); column++) {
                header.createCell(column).setCellValue(ListingWorkbook.TEMPLATE_COLUMNS.get(column));
            }
            // 保留模板示例行和空白行，确保只统计实际填写的商品行。
            sheet.createRow(1).createCell(0).setCellValue(ListingWorkbook.SAMPLE_LABEL);
            sheet.createRow(2).createCell(0).setCellValue(" ");
            for (int i = 1; i <= count; i++) {
                sheet.createRow(i + 2).createCell(0).setCellValue("台球杆" + i);
            }
            book.write(output);
        }

        var reader = new ListingWorkbook(dictionaries);
        String filename = "在售商品." + extension;
        if (count > 500) {
            assertThatThrownBy(() -> reader.read(filename, output.toByteArray()))
                    .isInstanceOfSatisfying(BizException.class, failure ->
                            assertThat(failure.errorCode()).isEqualTo(ErrorCode.INVALID_PARAMETER))
                    .hasMessage("每次最多导入 500 个非空数据行");
            return;
        }
        var rows = reader.read(filename, output.toByteArray());
        assertThat(rows).hasSize(500);
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            assertThat(row.error()).isNull();
            assertThat(row.rowNumber()).isEqualTo(i + 4);
            assertThat(row.productReference()).isEqualTo("台球杆" + (i + 1));
        }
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
        var references = items.stream().flatMap(row -> java.util.stream.Stream.of(row.productName(), row.skuCode()))
                .distinct().toList();
        var resolutions = new java.util.HashMap<String, ListingImportSkuResolution>();
        for (var row : items) {
            var valid = new ListingImportSkuResolution(row.skuCode(), false, null, null);
            var conflict = new ListingImportSkuResolution(null, true, null, null);
            resolutions.put(row.productName(), List.of("SKU-2", "SKU-3").contains(row.skuCode()) ? conflict : valid);
            resolutions.put(row.skuCode(), row.skuCode().equals("SKU-3") ? conflict : valid);
        }
        when(catalog.resolveImportSkus(references)).thenReturn(resolutions);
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
