package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.SaleError;
import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.dto.Actions;
import com.rigour.mall.catalog.api.dto.Filters;
import com.rigour.mall.catalog.api.dto.Listing;
import com.rigour.mall.catalog.api.dto.ListingPage;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.compress.archivers.zip.Zip64Mode;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.springframework.stereotype.Service;

/** 按在售清单口径分批读取商品及运营字段，并生成 Excel 工作簿。 */
@Service
public class ListingExports {
    private static final int PAGE_SIZE = 100;
    private static final int DATA_ROWS_PER_SHEET = SpreadsheetVersion.EXCEL2007.getMaxRows() - 1;
    private static final int EXCEL_SIGNIFICANT_DIGITS = 15;
    private static final String SHEET_NAME = "在售商品";
    private static final List<String> HEADERS = ListingWorkbook.TEMPLATE_COLUMNS;

    private final ListingCatalog catalog;
    private final ListingOperations operations;
    private final SystemDictionaries dictionaries;

    ListingExports(ListingCatalog catalog, ListingOperations operations, SystemDictionaries dictionaries) {
        this.catalog = catalog;
        this.operations = operations;
        this.dictionaries = dictionaries;
    }

    /** 读取当前渠道全量清单。每页独立查询，导出期间不持有跨页事务。 */
    public ListingExportFile prepare(Actions actions) throws IOException {
        var labels = dictionaries.listingLabels();
        var workbook = new SXSSFWorkbook(PAGE_SIZE);
        try {
            // 小工作簿使用普通 ZIP，避免强制 ZIP64 的数据描述符无法通过导入端的流式校验。
            workbook.setZip64Mode(Zip64Mode.AsNeeded);
            workbook.setCompressTempFiles(true);
            var dataStyle = ListingWorkbook.tableStyle(workbook);
            var headerStyle = headerStyle(workbook, dataStyle);
            var moneyStyle = workbook.createCellStyle();
            moneyStyle.cloneStyleFrom(dataStyle);
            moneyStyle.setDataFormat(workbook.createDataFormat().getFormat("0.00"));
            Sheet sheet = sheet(workbook, headerStyle, 1);
            int nextRow = 1;
            int sheetNumber = 1;
            Set<String> exported = new HashSet<>();
            var first = page(1, actions);
            long firstTotal = first.total();
            int lastPage = Math.toIntExact(Math.max(1, Math.ceilDiv(firstTotal, PAGE_SIZE)));

            for (int page = 1; page <= lastPage; page++) {
                var batch = page == 1 ? first : page(page, actions);
                if (batch.total() != firstTotal) {
                    throw listChanged();
                }
                Map<String, ListingOperationalData> metrics = operations.metrics(batch.items());
                var references = batch.items().stream()
                        .flatMap(row -> java.util.stream.Stream.of(row.productName(), row.skuCode())).distinct().toList();
                var matches = catalog.resolveImportSkus(references);
                for (var listing : batch.items()) {
                    if (!exported.add(listing.saleProductNo())) {
                        throw listChanged();
                    }
                    if (nextRow > DATA_ROWS_PER_SHEET) {
                        sheet = sheet(workbook, headerStyle, ++sheetNumber);
                        nextRow = 1;
                    }
                    var match = matches.get(listing.productName());
                    boolean useCode = match == null || match.ambiguous() || !listing.skuCode().equals(match.skuCode());
                    var codeMatch = matches.get(listing.skuCode());
                    String reference = !useCode ? listing.productName()
                            : codeMatch != null && listing.skuCode().equals(codeMatch.skuCode())
                                    ? listing.skuCode() : "SKU:" + listing.skuCode();
                    writeRow(sheet.createRow(nextRow++), listing, reference, metrics.get(listing.skuCode()),
                            dataStyle, moneyStyle, labels);
                }
            }
            if (exported.size() != firstTotal) {
                throw listChanged();
            }
            return new ListingExportFile(workbook, firstTotal);
        } catch (RuntimeException | Error failure) {
            try (workbook) {
                throw failure;
            }
        }
    }

    private ListingPage page(int page, Actions actions) {
        return catalog.list(new Filters(null, null, null, null, page, PAGE_SIZE), actions);
    }

    private static BizException listChanged() {
        return SaleError.LISTING_EXPORT_CHANGED.exception();
    }

    private static CellStyle headerStyle(SXSSFWorkbook workbook, CellStyle dataStyle) {
        var style = workbook.getXSSFWorkbook().createCellStyle();
        style.cloneStyleFrom(dataStyle);
        style.setAlignment(HorizontalAlignment.CENTER);
        var font = workbook.getXSSFWorkbook().createFont();
        font.setBold(true);
        font.setColor(new XSSFColor(HexFormat.of().parseHex("3B2A6B")));
        style.setFont(font);
        style.setFillForegroundColor(new XSSFColor(HexFormat.of().parseHex("EFE9FF")));
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        return style;
    }

    private static Sheet sheet(SXSSFWorkbook workbook, CellStyle style, int number) {
        var sheet = workbook.createSheet(number == 1 ? SHEET_NAME : SHEET_NAME + number);
        var header = sheet.createRow(0);
        header.setHeightInPoints(24);
        for (int column = 0; column < HEADERS.size(); column++) {
            text(header, column, HEADERS.get(column));
            header.getCell(column).setCellStyle(style);
            sheet.setColumnWidth(column, 256 * (column == 0 || column == 5 ? 34 : 15));
        }
        sheet.createFreezePane(0, 1);
        return sheet;
    }

    private static void writeRow(Row row, Listing listing, String reference, ListingOperationalData metrics,
                                 CellStyle dataStyle, CellStyle money, Map<String, Map<String, String>> labels) {
        text(row, 0, reference);
        // 十列不变。名称不唯一或与其他编码相同时写本行编码，批注仅供辨认。
        var helper = row.getSheet().getWorkbook().getCreationHelper();
        var anchor = helper.createClientAnchor();
        anchor.setCol1(0);
        anchor.setCol2(4);
        anchor.setRow1(row.getRowNum());
        anchor.setRow2(Math.min(DATA_ROWS_PER_SHEET, row.getRowNum() + 4));
        var note = row.getSheet().createDrawingPatriarch().createCellComment(anchor);
        var spec = listing.spec() == null || listing.spec().isBlank() ? "-" : listing.spec();
        note.setString(helper.createRichTextString((!reference.equals(listing.productName()) ? "商品名称 " + listing.productName() + "\n" : "")
                + "SKU 编码 " + listing.skuCode() + "\n规格 " + spec));
        row.getCell(0).setCellComment(note);
        text(row, 1, listing.categoryName());
        numeric(row, 2, listing.baseSalePrice());
        numeric(row, 3, metrics == null ? null : metrics.costPrice());
        String unit = listing.baseUnit();
        text(row, 4, unit == null ? null : labels.getOrDefault("product_unit", Map.of()).getOrDefault(unit, unit));
        text(row, 5, metrics == null ? null : metrics.supplierName());
        numeric(row, 6, metrics == null || metrics.stockQuantity() == null
                ? null : BigDecimal.valueOf(metrics.stockQuantity()));
        numeric(row, 7, BigDecimal.valueOf(metrics == null ? 0 : metrics.totalSalesQuantity()));
        text(row, 8, ListingWorkbook.statusLabel(listing.status(), labels));
        text(row, 9, ListingWorkbook.publishingLabel(listing.status(), labels));
        for (var cell : row) {
            int column = cell.getColumnIndex();
            cell.setCellStyle(column == 2 || column == 3 ? money : dataStyle);
        }
    }

    private static void text(Row row, int index, String value) {
        var cell = row.createCell(index, value == null ? CellType.BLANK : CellType.STRING);
        if (value != null) {
            cell.setCellValue(value);
        }
    }

    private static void numeric(Row row, int index, BigDecimal value) {
        if (value == null) {
            row.createCell(index, CellType.BLANK);
        } else if (value.stripTrailingZeros().precision() > EXCEL_SIGNIFICANT_DIGITS) {
            // Excel 数字只能保留 15 位有效数字，超出时用文本保全原值。
            text(row, index, value.toPlainString());
        } else {
            row.createCell(index, CellType.NUMERIC).setCellValue(value.doubleValue());
        }
    }
}
