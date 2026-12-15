package com.rigour.mall.web.admin.supply;

import com.rigour.mall.foundation.BizException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipInputStream;
import org.apache.commons.csv.CSVFormat;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.WorkbookFactory;

final class ReceiptFile {
    static final String[] HEADER = {"SKU编码", "单位", "数量"};
    record Line(int number, String code, String unit, int qty) {}

    private ReceiptFile() {}

    static List<Line> parse(String filename, byte[] content) {
        List<List<String>> rows = new ArrayList<>();
        try {
            String name = filename.toLowerCase(Locale.ROOT);
            if (name.endsWith(".csv")) {
                String csv = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
                try (var records = CSVFormat.DEFAULT.parse(new StringReader(csv.replaceFirst("^\uFEFF", "")))) {
                    for (var record : records) {
                        add(rows, record.toList());
                    }
                }
            } else if (name.endsWith(".xlsx") || name.endsWith(".xls")) {
                excel(content, rows);
            } else {
                throw BizException.badRequest("请选择 XLSX、XLS 或 UTF-8 CSV 文件");
            }
        } catch (BizException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw BizException.badRequest("无法解析入库文件，请按模板填写，不要使用加密或损坏的文件");
        }
        if (rows.isEmpty() || !rows.getFirst().equals(List.of(HEADER))) {
            throw BizException.badRequest("请按模板顺序填写 SKU编码、单位、数量");
        }
        if (rows.size() == 1) {
            throw BizException.badRequest("请至少填写一行商品");
        }
        var lines = new ArrayList<Line>();
        for (int i = 1; i < rows.size(); i++) {
            var row = rows.get(i);
            String unit = switch (row.get(1)) {
                case "件", "单个" -> "PIECE";
                case "箱", "整箱" -> "BOX";
                default -> throw BizException.badRequest("第 " + (i + 1) + " 行单位请填件或箱");
            };
            if (row.get(0).isBlank() || row.get(0).length() > 64 || !row.get(2).matches("[1-9][0-9]{0,9}")
                    || Long.parseLong(row.get(2)) > Integer.MAX_VALUE) {
                throw BizException.badRequest("第 " + (i + 1) + " 行需要有效 SKU 编码及正整数数量");
            }
            lines.add(new Line(i + 1, row.get(0), unit, Integer.parseInt(row.get(2))));
        }
        return lines;
    }

    private static void add(List<List<String>> rows, List<String> values) {
        if (values.stream().allMatch(String::isBlank)) {
            return;
        }
        if (values.size() != HEADER.length || rows.size() > 500) {
            throw BizException.badRequest("每行必须包含三列，商品明细不超过 500 行");
        }
        rows.add(values.stream().map(String::strip).toList());
    }

    private static void excel(byte[] bytes, List<List<String>> rows) throws IOException {
        // 模板只有三列，限制工作簿展开后的总量，避免异常文件耗尽内存。
        if (bytes.length > 1 && bytes[0] == 'P' && bytes[1] == 'K') {
            try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
                long total = 0;
                int entries = 0;
                byte[] buffer = new byte[8192];
                while (zip.getNextEntry() != null) {
                    if (++entries > 128) {
                        throw BizException.badRequest("工作簿内容过多，请使用空白模板录入");
                    }
                    int read;
                    while ((read = zip.read(buffer)) != -1) {
                        total += read;
                        if (total > 8L * 1024 * 1024) {
                            throw BizException.badRequest("工作簿内容过大，请使用空白模板录入");
                        }
                    }
                }
            }
        }
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            if (workbook.getNumberOfSheets() != 1) {
                throw BizException.badRequest("每次只能上传一个工作表");
            }
            for (var row : workbook.getSheetAt(0)) {
                if (row.getLastCellNum() > HEADER.length) {
                    throw BizException.badRequest("请按入库模板保留三列");
                }
                // 数字编码已经丢失前导零或有效位，不能按底层数值匹配另一个 SKU。
                var sku = row.getCell(0);
                if (sku != null && sku.getCellType() == CellType.NUMERIC) {
                    throw BizException.badRequest("第 " + (row.getRowNum() + 1) + " 行 SKU 编码请以文本格式重新填写");
                }
                add(rows, List.of(text(sku), text(row.getCell(1)), text(row.getCell(2))));
            }
        }
    }

    private static String text(Cell cell) {
        if (cell == null) {
            return "";
        }
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();
            case BLANK -> "";
            default -> throw BizException.badRequest("请使用文本或数值，模板不接受公式");
        };
    }
}
