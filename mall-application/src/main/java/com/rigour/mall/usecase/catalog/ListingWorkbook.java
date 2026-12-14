package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.dto.ListingImportDraft;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.foundation.BizException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.poi.hssf.record.SupBookRecord;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.hssf.util.HSSFColor;
import org.apache.poi.poifs.filesystem.FileMagic;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

/** 生成原型十列 XLS 模板，读取新模板和原有 SKU 格式工作簿。 */
@Component
final class ListingWorkbook {
    static final int MAX_FILE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_ROWS = 500;
    private static final int MAX_ZIP_ENTRIES = 200;
    private static final long MAX_UNCOMPRESSED_BYTES = 48L * 1024 * 1024;
    private static final String TEMPLATE_NAME = "在售商品-导入模板";
    private static final String LEGACY_SHEET = "在售商品";
    private static final String SAMPLE_LABEL = "（示例行，导入前请删除）";
    private static final List<String> TEMPLATE_COLUMNS = List.of(
            "商品名称", "品类", "售卖价格", "成本价", "单位", "供应商名称", "库存", "累计销量", "商品状态", "发布状态");
    private static final List<Object> SAMPLE = List.of(
            SAMPLE_LABEL, "台呢 / 台布", 1280, 680, "卷", "瑞森纺织", 4, 307, "在售", true);
    private static final List<Integer> COLUMN_WIDTH = List.of(30, 16, 13, 13, 9, 17, 10, 13, 14, 14);
    private static final List<String> LEGACY_COLUMNS =
            List.of("SKU编码", "售卖单位", "箱规", "商品描述", "图片对象键", "货架状态", "当前版本");

    byte[] template() {
        try (var book = new HSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            short background = HSSFColor.HSSFColorPredefined.LAVENDER.getIndex();
            short foreground = HSSFColor.HSSFColorPredefined.INDIGO.getIndex();
            var palette = book.getCustomPalette();
            palette.setColorAtIndex(background, (byte) 0xef, (byte) 0xe9, (byte) 0xff);
            palette.setColorAtIndex(foreground, (byte) 0x3b, (byte) 0x2a, (byte) 0x6b);
            var headerStyle = book.createCellStyle();
            var font = book.createFont();
            font.setBold(true);
            font.setColor(foreground);
            headerStyle.setFont(font);
            headerStyle.setFillForegroundColor(background);
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            var rowStyle = book.createCellStyle();
            rowStyle.setBorderTop(BorderStyle.THIN);
            rowStyle.setBorderBottom(BorderStyle.THIN);
            rowStyle.setBorderLeft(BorderStyle.THIN);
            rowStyle.setBorderRight(BorderStyle.THIN);
            headerStyle.setBorderTop(BorderStyle.THIN);
            headerStyle.setBorderBottom(BorderStyle.THIN);
            headerStyle.setBorderLeft(BorderStyle.THIN);
            headerStyle.setBorderRight(BorderStyle.THIN);
            var nameStyle = book.createCellStyle();
            nameStyle.cloneStyleFrom(rowStyle);
            nameStyle.setDataFormat(book.createDataFormat().getFormat("@"));

            var sheet = book.createSheet(TEMPLATE_NAME);
            var header = sheet.createRow(0);
            header.setHeightInPoints(24);
            var example = sheet.createRow(1);
            sheet.setDefaultColumnStyle(0, nameStyle);
            for (int column = 0; column < TEMPLATE_COLUMNS.size(); column++) {
                var title = header.createCell(column, CellType.STRING);
                title.setCellValue(TEMPLATE_COLUMNS.get(column));
                title.setCellStyle(headerStyle);
                sheet.setColumnWidth(column, COLUMN_WIDTH.get(column) * 256);
                var cell = example.createCell(column);
                Object sampleValue = SAMPLE.get(column);
                if (sampleValue instanceof Integer number) {
                    cell.setCellValue(number);
                } else if (sampleValue instanceof Boolean published) {
                    cell.setCellValue(published);
                } else {
                    cell.setCellValue((String) sampleValue);
                }
                cell.setCellStyle(column == 0 ? nameStyle : rowStyle);
            }
            book.write(output);
            return output.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException("无法生成在售商品导入模板", impossible);
        }
    }

    List<ListingWorkbookRow> read(byte[] file) {
        try (var workbook = open(file)) {
            var sheet = workbook.getSheet(TEMPLATE_NAME);
            if (sheet == null) {
                sheet = workbook.getSheet(LEGACY_SHEET);
            }
            if (sheet == null && workbook.getNumberOfSheets() == 1) {
                sheet = workbook.getSheetAt(0);
            }
            if (sheet == null) {
                throw invalidTemplate();
            }
            boolean prototype = headerMatches(sheet.getRow(0), TEMPLATE_COLUMNS);
            if (!prototype && !headerMatches(sheet.getRow(0), LEGACY_COLUMNS)) {
                throw invalidTemplate();
            }
            var result = new ArrayList<ListingWorkbookRow>();
            for (Row row : sheet) {
                if (row.getRowNum() == 0 || blank(row) || (prototype && sample(row.getCell(0)))) {
                    continue;
                }
                if (result.size() == MAX_ROWS) {
                    throw BizException.badRequest("每次最多导入 500 个非空数据行");
                }
                int rowNumber = row.getRowNum() + 1;
                try {
                    validateCells(row, prototype ? TEMPLATE_COLUMNS.size() : LEGACY_COLUMNS.size());
                    var parsed = prototype
                            ? new ListingWorkbookRow(rowNumber, null, productReference(row), null)
                            : new ListingWorkbookRow(rowNumber, legacyDraft(row), null, null);
                    result.add(parsed);
                } catch (BizException invalidRow) {
                    result.add(new ListingWorkbookRow(rowNumber, null, null, invalidRow.getMessage()));
                }
            }
            if (result.isEmpty()) {
                throw BizException.badRequest("导入模板没有可处理的数据行，请填写实际商品");
            }
            return List.copyOf(result);
        } catch (BizException expected) {
            throw expected;
        } catch (IOException | RuntimeException malformed) {
            throw invalidTemplate();
        }
    }

    private static Workbook open(byte[] file) throws IOException {
        return switch (FileMagic.valueOf(file)) {
            case OOXML -> {
                verifyArchive(file);
                yield new XSSFWorkbook(new ByteArrayInputStream(file));
            }
            case OLE2 -> openXls(file);
            default -> throw invalidTemplate();
        };
    }

    private static Workbook openXls(byte[] file) throws IOException {
        try (var archive = new POIFSFileSystem(new ByteArrayInputStream(file))) {
            if (archive.getRoot().hasEntryCaseInsensitive("_VBA_PROJECT_CUR")
                    || archive.getRoot().hasEntryCaseInsensitive("Macros")) {
                throw invalidTemplate();
            }
            var workbook = new HSSFWorkbook(archive, false);
            boolean hasExternalBook = workbook.getInternalWorkbook().getRecords().stream()
                    .anyMatch(record -> record instanceof SupBookRecord link && link.isExternalReferences());
            if (hasExternalBook) {
                throw invalidTemplate();
            }
            return workbook;
        }
    }

    private static void verifyArchive(byte[] file) {
        // 工作簿字节限额与解压限额分别校验，禁止外部链接和含宏的文件部件。
        long expanded = 0;
        var entries = new HashSet<String>();
        byte[] buffer = new byte[8192];
        try (var archive = new ZipInputStream(new ByteArrayInputStream(file))) {
            for (ZipEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry()) {
                String name = entry.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (!entries.add(lower) || entries.size() > MAX_ZIP_ENTRIES || name.startsWith("/")
                        || name.contains("\\") || name.contains("../") || lower.startsWith("xl/externallinks/")
                        || lower.contains("vbaproject")) {
                    throw invalidTemplate();
                }
                for (int read = archive.read(buffer); read != -1; read = archive.read(buffer)) {
                    expanded += read;
                    if (expanded > MAX_UNCOMPRESSED_BYTES) {
                        throw invalidTemplate();
                    }
                }
            }
        } catch (IOException malformed) {
            throw invalidTemplate();
        }
        if (!entries.contains("[content_types].xml") || !entries.contains("xl/workbook.xml")) {
            throw invalidTemplate();
        }
    }

    private static boolean headerMatches(Row row, List<String> columns) {
        if (row == null) {
            return false;
        }
        for (int index = 0; index < columns.size(); index++) {
            Cell cell = row.getCell(index);
            if (cell == null || cell.getCellType() != CellType.STRING
                    || !columns.get(index).equals(cell.getStringCellValue().strip())) {
                return false;
            }
        }
        for (Cell cell : row) {
            if (cell.getColumnIndex() >= columns.size() && !blank(cell)) {
                return false;
            }
        }
        return true;
    }

    private static void validateCells(Row row, int columns) {
        for (Cell cell : row) {
            if (cell.getCellType() == CellType.FORMULA) {
                throw BizException.badRequest("导入单元格不能使用公式");
            }
            if (cell.getColumnIndex() >= columns && !blank(cell)) {
                throw BizException.badRequest("数据行含模板以外的字段");
            }
        }
    }

    private static String productReference(Row row) {
        String reference = text(row, 0, "商品名称或 SKU 编码");
        if (reference.isEmpty() || reference.length() > 160) {
            throw BizException.badRequest("商品名称须填写商品主档准确名称或 SKU 编码");
        }
        String status = text(row, 8, "商品状态").toUpperCase(Locale.ROOT);
        switch (status) {
            case "", "PENDING", "待发布" -> {
            }
            case "ON_SALE", "在售" -> throw publishAfterImport();
            case "OFF_SHELF", "停售" -> throw BizException.badRequest("新模板只能登记待发布货架，请在在售清单中办理停售");
            default -> throw BizException.badRequest("商品状态留空或填写「待发布」");
        }
        Cell publication = row.getCell(9);
        String published = blank(publication) ? "" : publication.getCellType() == CellType.BOOLEAN
                ? Boolean.toString(publication.getBooleanCellValue())
                : text(row, 9, "发布状态").toLowerCase(Locale.ROOT);
        return switch (published) {
            case "", "否", "false", "待发布", "未发布" -> reference;
            case "是", "true", "已发布" -> throw publishAfterImport();
            default -> throw BizException.badRequest("发布状态留空或填写「否」「false」");
        };
    }

    private static BizException publishAfterImport() {
        return BizException.badRequest("请填写待发布或留空，导入后补齐图片和描述再发布");
    }

    private static boolean sample(Cell cell) {
        return cell != null && cell.getCellType() == CellType.STRING
                && SAMPLE_LABEL.equals(cell.getStringCellValue().strip());
    }

    private static ListingImportDraft legacyDraft(Row row) {
        String sku = text(row, 0, "SKU编码");
        if (sku.isEmpty() || sku.length() > 64) {
            throw BizException.badRequest("SKU 编码须填写 1–64 个字符的文本");
        }
        SaleUnitMode mode = switch (text(row, 1, "售卖单位").toUpperCase(Locale.ROOT)) {
            case "SINGLE", "单个", "按件" -> SaleUnitMode.SINGLE;
            case "CASE", "整箱", "按箱" -> SaleUnitMode.CASE;
            default -> throw BizException.badRequest("售卖单位须填写 SINGLE 或 CASE");
        };
        Long legacyPackQty = wholeNumber(row, 2, "箱规");
        if (legacyPackQty == null || legacyPackQty < 1 || legacyPackQty > Integer.MAX_VALUE) {
            throw BizException.badRequest("箱规须填写大于 0 的整数");
        }
        String description = text(row, 3, "商品描述");
        String imageKeys = text(row, 4, "图片对象键");
        List<String> images = Arrays.stream(imageKeys.split("[;；\\r\\n]+"))
                .map(String::strip).filter(key -> !key.isEmpty()).toList();
        ListingStatus status = switch (text(row, 5, "货架状态").toUpperCase(Locale.ROOT)) {
            case "" -> null;
            case "PENDING", "待发布" -> ListingStatus.PENDING;
            case "ON_SALE", "在售" -> ListingStatus.ON_SALE;
            case "OFF_SHELF", "停售" -> ListingStatus.OFF_SHELF;
            default -> throw BizException.badRequest("货架状态须填写 PENDING、ON_SALE、OFF_SHELF 或留空");
        };
        int boxQty = mode == SaleUnitMode.SINGLE ? 1 : legacyPackQty.intValue();
        Integer casePackQty = mode == SaleUnitMode.SINGLE && legacyPackQty == 1 ? null : legacyPackQty.intValue();
        Long version = wholeNumber(row, 6, "当前版本");
        return new ListingImportDraft(sku, mode, boxQty, casePackQty, description, images, status, version);
    }

    private static String text(Row row, int index, String label) {
        Cell cell = row.getCell(index);
        if (blank(cell)) {
            return "";
        }
        if (cell.getCellType() != CellType.STRING) {
            throw BizException.badRequest(label + "须填写文本");
        }
        return cell.getStringCellValue().strip();
    }

    private static Long wholeNumber(Row row, int index, String label) {
        Cell cell = row.getCell(index);
        if (blank(cell)) {
            return null;
        }
        try {
            if (cell.getCellType() == CellType.NUMERIC) {
                double value = cell.getNumericCellValue();
                if (Math.abs(value) > 9_007_199_254_740_991D) {
                    throw new ArithmeticException();
                }
                return BigDecimal.valueOf(value).longValueExact();
            }
            if (cell.getCellType() == CellType.STRING) {
                return Long.valueOf(cell.getStringCellValue().strip());
            }
        } catch (ArithmeticException | NumberFormatException invalid) {
            throw BizException.badRequest(label + "须填写有效整数");
        }
        throw BizException.badRequest(label + "须填写有效整数");
    }

    private static boolean blank(Row row) {
        for (Cell cell : row) {
            if (!blank(cell)) {
                return false;
            }
        }
        return true;
    }

    private static boolean blank(Cell cell) {
        return cell == null || cell.getCellType() == CellType.BLANK
                || (cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank());
    }

    private static BizException invalidTemplate() {
        return BizException.badRequest("请上传按在售商品模板填写的有效 XLS 或 XLSX 工作簿");
    }
}
