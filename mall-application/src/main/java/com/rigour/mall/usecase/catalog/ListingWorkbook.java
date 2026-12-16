package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.dto.ListingImportDraft;
import com.rigour.mall.catalog.api.dto.ListingImportPatch;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.poi.hssf.record.SupBookRecord;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.poifs.filesystem.FileMagic;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/** 生成原型十列 XLS 模板，读取新模板和原有 SKU 格式工作簿。 */
@Component
final class ListingWorkbook {
    static final int MAX_FILE_BYTES = 8 * 1024 * 1024;
    static final int MAX_ROWS = 500;
    private static final int MAX_ZIP_ENTRIES = 200;
    private static final long MAX_UNCOMPRESSED_BYTES = 48L * 1024 * 1024;
    private static final String TEMPLATE_NAME = "在售商品-导入模板";
    private static final String LEGACY_SHEET = "在售商品";
    static final String SAMPLE_LABEL = "（示例行，导入前请删除）";
    static final List<String> TEMPLATE_COLUMNS = List.of(
            "商品名称", "品类", "售卖价格", "成本价", "单位", "供应商名称", "库存", "累计销量", "商品状态", "发布状态");
    private static final List<Integer> COLUMN_WIDTH = List.of(24, 12, 10, 9, 7, 13, 7, 10, 10, 10);
    private static final List<String> LEGACY_COLUMNS =
            List.of("SKU编码", "售卖单位", "箱规", "商品描述", "图片对象键", "货架状态", "当前版本");
    // 保留既有文件中的中文、编码和布尔值，字典改名后仍能识别。
    private static final Map<String, String> MODE_ALIASES = Map.of(
            "SINGLE", "SINGLE", "单个", "SINGLE", "按件", "SINGLE", "CASE", "CASE", "整箱", "CASE", "按箱", "CASE");
    private static final Map<String, String> STATUS_ALIASES = Map.of(
            "PENDING", "PENDING", "待发布", "PENDING", "ON_SALE", "ON_SALE", "在售", "ON_SALE",
            "OFF_SHELF", "OFF_SHELF", "停售", "OFF_SHELF");
    private static final Map<String, String> PUBLISHING_ALIASES = Map.of(
            "PUBLISHED", "PUBLISHED", "UNPUBLISHED", "UNPUBLISHED",
            "是", "PUBLISHED", "TRUE", "PUBLISHED", "已发布", "PUBLISHED", "否", "UNPUBLISHED",
            "FALSE", "UNPUBLISHED", "待发布", "UNPUBLISHED", "未发布", "UNPUBLISHED");
    private final SystemDictionaries dictionaries;

    ListingWorkbook(SystemDictionaries dictionaries) {
        this.dictionaries = dictionaries;
    }

    byte[] template() {
        var labels = dictionaries.listingLabels();
        var sample = List.of(SAMPLE_LABEL, "台呢 / 台布", 1280, 680,
                labels.getOrDefault("product_unit", Map.of()).getOrDefault("卷", "卷"), "瑞森纺织", 4, 307,
                labels.getOrDefault("catalog_listing_status", Map.of()).getOrDefault("ON_SALE", "ON_SALE"), true);
        try (var book = new HSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var rowStyle = book.createCellStyle();
            rowStyle.setBorderTop(BorderStyle.THIN);
            rowStyle.setBorderBottom(BorderStyle.THIN);
            rowStyle.setBorderLeft(BorderStyle.THIN);
            rowStyle.setBorderRight(BorderStyle.THIN);
            rowStyle.setVerticalAlignment(VerticalAlignment.CENTER);
            var headerStyle = book.createCellStyle();
            headerStyle.cloneStyleFrom(rowStyle);
            headerStyle.setAlignment(HorizontalAlignment.CENTER);
            var font = book.createFont();
            font.setBold(true);
            headerStyle.setFont(font);

            // 整列只设置文本格式以保留编码前导零，边框仅应用于表头和示例行。
            var textColumn = book.createCellStyle();
            textColumn.setDataFormat(book.createDataFormat().getFormat("@"));
            var nameStyle = book.createCellStyle();
            nameStyle.cloneStyleFrom(rowStyle);
            nameStyle.setDataFormat(textColumn.getDataFormat());

            var sheet = book.createSheet(TEMPLATE_NAME);
            var header = sheet.createRow(0);
            var example = sheet.createRow(1);
            sheet.setDefaultColumnStyle(0, textColumn);
            for (int column = 0; column < TEMPLATE_COLUMNS.size(); column++) {
                var title = header.createCell(column, CellType.STRING);
                title.setCellValue(TEMPLATE_COLUMNS.get(column));
                title.setCellStyle(headerStyle);
                sheet.setColumnWidth(column, COLUMN_WIDTH.get(column) * 256);
                var cell = example.createCell(column);
                Object sampleValue = sample.get(column);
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

    List<ListingWorkbookRow> read(String filename, byte[] file) {
        var labels = dictionaries.listingLabels();
        if (filename.endsWith(".csv")) {
            return ListingCsv.read(file, labels);
        }
        try (var workbook = open(filename, file)) {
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
                            ? new ListingWorkbookRow(rowNumber, null, patch(row, labels), null)
                            : new ListingWorkbookRow(rowNumber, legacyDraft(row, labels), null, null);
                    result.add(parsed);
                } catch (BizException invalidRow) {
                    result.add(new ListingWorkbookRow(rowNumber, null, null, invalidRow.getMessage()));
                }
            }
            if (result.isEmpty()) {
                throw BizException.badRequest("导入模板没有可处理的数据行，请填写实际商品");
            }
            return List.copyOf(result);
        } catch (BizException | DataAccessException expected) {
            throw expected;
        } catch (IOException | RuntimeException malformed) {
            throw invalidTemplate();
        }
    }

    private static Workbook open(String filename, byte[] file) throws IOException {
        // 浏览器的 MIME 类型不稳定，文件签名和扩展名须同时匹配，避免把改名文件按其他格式处理。
        FileMagic format = FileMagic.valueOf(file);
        if (format == FileMagic.OOXML && filename.endsWith(".xlsx")) {
            verifyArchive(file);
            return new XSSFWorkbook(new ByteArrayInputStream(file));
        }
        if (format == FileMagic.OLE2 && filename.endsWith(".xls")) {
            return openXls(file);
        }
        throw invalidTemplate();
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

    private static ListingImportPatch patch(Row row, Map<String, Map<String, String>> labels) {
        Cell publication = row.getCell(9);
        String published = blank(publication) ? "" : publication.getCellType() == CellType.BOOLEAN
                ? Boolean.toString(publication.getBooleanCellValue())
                : text(row, 9, "发布状态");
        return patch(text(row, 0, "商品名称或 SKU 编码"), text(row, 4, "单位"), text(row, 8, "商品状态"), published, labels);
    }

    // Excel 与 CSV 共用状态校验。是否可发布须在锁定真实货架后，按员工权限、有效主档及图文复核。
    static ListingImportPatch patch(String reference, String unit, String status, String published,
                                    Map<String, Map<String, String>> labels) {
        if (reference.isEmpty() || reference.length() > 160) {
            throw BizException.badRequest("商品名称须填写商品主档准确名称或 SKU 编码");
        }
        SaleUnitMode mode = saleMode(unit, labels, false);
        ListingStatus target = listingStatus(status, labels);
        Boolean publish = switch (resolve(published, "发布状态", PUBLISHING_ALIASES,
                labels.getOrDefault("catalog_listing_publishing_status", Map.of()))) {
            case "" -> null;
            case "UNPUBLISHED" -> false;
            case "PUBLISHED" -> true;
            case null, default -> throw BizException.badRequest("发布状态无法识别，请填写有效状态、TRUE、FALSE 或留空");
        };
        if (target != null && publish != null && publish != (target == ListingStatus.ON_SALE)) {
            throw BizException.badRequest("商品状态与发布状态不一致，仅在售商品为已发布");
        }
        return new ListingImportPatch(reference, mode, target, publish);
    }

    private static ListingStatus listingStatus(String value, Map<String, Map<String, String>> labels) {
        return switch (resolve(value, "商品状态", STATUS_ALIASES, labels.getOrDefault("catalog_listing_status", Map.of()))) {
            case "" -> null;
            case "PENDING" -> ListingStatus.PENDING;
            case "ON_SALE" -> ListingStatus.ON_SALE;
            case "OFF_SHELF" -> ListingStatus.OFF_SHELF;
            case null, default -> throw BizException.badRequest("商品状态无法识别，请填写有效状态或留空");
        };
    }

    private static SaleUnitMode saleMode(String unit, Map<String, Map<String, String>> labels, boolean legacy) {
        String code = resolve(unit, "售卖单位", MODE_ALIASES, labels.getOrDefault("catalog_listing_unit_mode", Map.of()));
        SaleUnitMode mode = switch (code) {
            case "SINGLE" -> SaleUnitMode.SINGLE;
            case "CASE" -> SaleUnitMode.CASE;
            case null, default -> null;
        };
        if (legacy && mode == null) {
            throw BizException.badRequest("售卖单位须填写 SINGLE、CASE 或对应字典名称");
        }
        // 十列模板的单位列同时承担主档单位回显和显式改售卖方式。重名时拒绝该行，避免回导改变原箱规。
        if (!legacy && mode != null) {
            var units = labels.getOrDefault("product_unit", Map.of());
            if (units.entrySet().stream().anyMatch(entry -> unit.equalsIgnoreCase(entry.getKey())
                    || unit.equalsIgnoreCase(entry.getValue().strip()))) {
                throw BizException.badRequest("售卖单位与商品主单位重名，请留空保留原售卖方式或填写明确编码");
            }
        }
        return mode;
    }

    /** 只在本列查找启用的名称。重名或与旧协议冲突时逐行报错，避免误发布。 */
    private static String resolve(String value, String field, Map<String, String> aliases, Map<String, String> labels) {
        if (value.isEmpty()) {
            return "";
        }
        String code = aliases.get(value.toUpperCase(Locale.ROOT));
        for (var entry : labels.entrySet()) {
            if (!value.equalsIgnoreCase(entry.getValue().strip())) {
                continue;
            }
            if (code != null && !code.equals(entry.getKey())) {
                throw BizException.badRequest(field + "名称存在歧义，请检查字典配置");
            }
            code = entry.getKey();
        }
        // 空字符串表示不修改，null 表示非空但没有匹配。十列模板允许填写纯展示的基础单位。
        return "—".equals(value) ? null : code;
    }

    private static boolean sample(Cell cell) {
        return cell != null && cell.getCellType() == CellType.STRING
                && SAMPLE_LABEL.equals(cell.getStringCellValue().strip());
    }

    private static ListingImportDraft legacyDraft(Row row, Map<String, Map<String, String>> labels) {
        String sku = text(row, 0, "SKU编码");
        if (sku.isEmpty() || sku.length() > 64) {
            throw BizException.badRequest("SKU 编码须填写 1–64 个字符的文本");
        }
        SaleUnitMode mode = saleMode(text(row, 1, "售卖单位"), labels, true);
        Long legacyPackQty = wholeNumber(row, 2, "箱规");
        if (legacyPackQty == null || legacyPackQty < 1 || legacyPackQty > Integer.MAX_VALUE) {
            throw BizException.badRequest("箱规须填写大于 0 的整数");
        }
        String description = text(row, 3, "商品描述");
        String imageKeys = text(row, 4, "图片对象键");
        List<String> images = Arrays.stream(imageKeys.split("[;；\\r\\n]+"))
                .map(String::strip).filter(key -> !key.isEmpty()).toList();
        ListingStatus status = listingStatus(text(row, 5, "货架状态"), labels);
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
        return BizException.badRequest("请上传按在售商品模板填写的有效 XLSX、XLS 或 CSV 文件");
    }
}
