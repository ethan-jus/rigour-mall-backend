package com.rigour.mall.web.admin.masterdata;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.tabular.ImportColumns;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.apache.commons.csv.CSVFormat;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.Cell;
import org.springframework.web.multipart.MultipartFile;

/** 03 俱乐部专用格式。保留共享 XLSX 读取器的表头、行数、精度和公式限制。 */
final class ClubImportReader {
    private ClubImportReader() {}

    record Batch(byte[] bytes, List<Row> rows) {}

    static Batch read(ImportColumns columns, MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize() > 2 * 1024 * 1024 || file.getOriginalFilename() == null) {
            throw BizException.badRequest("请选择不超过 2 MB 的非空文件");
        }
        String name = file.getOriginalFilename().toLowerCase(Locale.ROOT);
        byte[] bytes = file.getBytes();
        if (name.endsWith(".xlsx")) return new Batch(bytes, WorkbookReader.read(columns, bytes));
        var rows = new ArrayList<Row>();
        try {
            if (name.endsWith(".csv")) {
                var decoded = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                if (decoded.startsWith("\uFEFF")) decoded = decoded.substring(1);
                try (var csv = CSVFormat.DEFAULT.parse(new java.io.StringReader(decoded))) {
                    for (var record : csv) {
                        add(columns, rows, Math.toIntExact(record.getRecordNumber()), record.toList());
                    }
                }
            } else if (name.endsWith(".xls")) {
                try (var fs = new POIFSFileSystem(new ByteArrayInputStream(bytes))) {
                    for (var entry : fs.getRoot()) {
                        if (entry.isDirectoryEntry()) throw BizException.badRequest("请勿导入含宏或嵌入对象的工作簿");
                    }
                    try (var book = new HSSFWorkbook(fs)) {
                        if (book.getNumberOfSheets() != 1 || book.getSheetAt(0).getLastRowNum() > 500) {
                            throw BizException.badRequest("仅支持单个工作表，最多 500 行数据");
                        }
                        var sheet = book.getSheetAt(0);
                        if (sheet.getRow(0) == null) throw BizException.badRequest("缺少模板表头");
                        int width = columns.headers().size();
                        for (var row : sheet) {
                            var values = new ArrayList<>(Collections.nCopies(width, ""));
                            for (var cell : row) {
                                if (cell.getColumnIndex() >= width) throw BizException.badRequest("请勿增加模板列");
                                values.set(cell.getColumnIndex(), value(cell));
                            }
                            add(columns, rows, row.getRowNum() + 1, values);
                        }
                    }
                }
            } else {
                throw BizException.badRequest("仅支持 .xlsx / .xls / .csv 文件");
            }
        } catch (BizException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw BizException.badRequest("无法读取文件，请使用未加密的工作簿或 UTF-8 编码的 CSV");
        }
        if (rows.isEmpty()) throw BizException.badRequest("没有可导入的数据行");
        return new Batch(bytes, rows);
    }

    private static String value(Cell cell) {
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue().strip();
            case BLANK -> "";
            case NUMERIC -> {
                var number = BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros();
                if (number.precision() > 15 || number.precision() - number.scale() > 15) {
                    throw BizException.badRequest("数字过长，请按文本重新填写原值");
                }
                yield number.toPlainString();
            }
            default -> throw BizException.badRequest("请勿填写公式或错误值");
        };
    }

    private static void add(ImportColumns columns, List<Row> rows, int line, List<String> values) {
        if (line > 501) throw BizException.badRequest("单次最多导入 500 行");
        if (line == 1) {
            if (!columns.headers().equals(values)) throw BizException.badRequest("表头不匹配，请下载对应模板并保留首行");
        } else if (!values.stream().allMatch(String::isBlank)) {
            rows.add(columns.bind(line, values));
        }
    }
}
