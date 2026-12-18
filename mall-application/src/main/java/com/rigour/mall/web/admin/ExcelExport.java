package com.rigour.mall.web.admin;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;

/** 按行写入，保留单号前导零，不把业务内容解析为公式。 */
public final class ExcelExport implements AutoCloseable {
    public static final String MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final Pattern PERCENT = Pattern.compile("[0-9]{1,3}(?:[.][0-9]{1,6})?%");
    private final SXSSFWorkbook book = new SXSSFWorkbook(100);
    private final Sheet sheet = book.createSheet("清单");
    private final Map<String, CellStyle> formats = new HashMap<>();
    private int index;

    public ExcelExport(String... header) {
        sheet.createFreezePane(0, 1);
        sheet.setDefaultColumnWidth(24);
        CellStyle style = book.createCellStyle();
        var font = book.createFont();
        font.setBold(true);
        style.setFont(font);
        row(header);
        sheet.getRow(0).forEach(cell -> cell.setCellStyle(style));
    }

    public void row(String... fields) {
        var row = sheet.createRow(index++);
        for (int i = 0; i < fields.length; i++) {
            row.createCell(i).setCellValue(fields[i] == null ? "" : fields[i]);
        }
    }

    /** 仅对主动指定版式的导出设置列宽，沿用导入模板原来的文本行为。 */
    public void widths(int... widths) {
        var heading = sheet.getRow(0);
        if (widths.length != heading.getLastCellNum()) throw new IllegalArgumentException("导出表头与列宽不匹配");
        for (int i = 0; i < widths.length; i++) sheet.setColumnWidth(i, widths[i] * 256);
        heading.setHeightInPoints(20);
        var header = (XSSFCellStyle) heading.getCell(0).getCellStyle();
        header.setAlignment(HorizontalAlignment.CENTER);
        header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        header.setFillForegroundColor(new XSSFColor(HexFormat.of().parseHex("EFE9FF"), null));
        XSSFFont font = header.getFont();
        font.setColor(new XSSFColor(HexFormat.of().parseHex("3B2A6B"), null));
        grid(header);
    }

    /** 仅转换完整的百分比标签。历史字典说明和缺失值原样保留。 */
    public static Object percent(String label) {
        if (label == null) return null;
        if (!PERCENT.matcher(label).matches()) return label;
        var points = new BigDecimal(label.substring(0, label.length() - 1));
        return new Percentage(points.movePointLeft(2), points.scale());
    }

    private record Percentage(BigDecimal value, int scale) {}

    /** 由调用方传入原始类型。绝不把字符串形式的业务编号、税号和票号推断成数字。 */
    public void dataRow(Object... fields) {
        var row = sheet.createRow(index++);
        for (int i = 0; i < fields.length; i++) {
            Cell cell = row.createCell(i);
            Object value = fields[i];
            if (value == null) {
                cell.setCellStyle(style("@"));
                continue;
            }
            if (value instanceof LocalDateTime time) {
                cell.setCellValue(time.withNano(0));
                cell.setCellStyle(style("yyyy-mm-dd hh:mm:ss"));
            } else if (value instanceof LocalDate date) {
                cell.setCellValue(date);
                cell.setCellStyle(style("yyyy-mm-dd"));
            } else if (value instanceof Percentage rate) {
                cell.setCellValue(rate.value().doubleValue());
                cell.setCellStyle(style(rate.scale() == 0 ? "0%" : "0." + "0".repeat(rate.scale()) + "%"));
            } else if (value instanceof BigDecimal amount && amount.stripTrailingZeros().precision() <= 15) {
                cell.setCellValue(amount.doubleValue());
                cell.setCellStyle(style("#,##0.00"));
            } else if (value instanceof Integer || (value instanceof Long n && n > -1_000_000_000_000_000L
                    && n < 1_000_000_000_000_000L)) {
                cell.setCellValue(((Number) value).doubleValue());
                cell.setCellStyle(style("0"));
            } else {
                cell.setCellValue(value instanceof BigDecimal amount ? amount.toPlainString() : value.toString());
                cell.setCellStyle(style("@"));
            }
        }
    }

    private CellStyle style(String format) {
        return formats.computeIfAbsent(format, pattern -> {
            var style = book.createCellStyle();
            style.setDataFormat(book.createDataFormat().getFormat(pattern));
            grid(style);
            style.setWrapText("@".equals(pattern));
            return style;
        });
    }

    private static void grid(CellStyle style) {
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
    }

    public void textColumn(int column) {
        var style = book.createCellStyle();
        style.setDataFormat(book.createDataFormat().getFormat("@"));
        sheet.setDefaultColumnStyle(column, style);
    }

    // 查询和组装全部成功后才提交响应，异常退出时 close 只释放临时文件。
    public void write(HttpServletResponse response, String filename) throws IOException {
        response.setContentType(MIME);
        response.setHeader("Content-Disposition", "attachment; filename=" + filename);
        book.write(response.getOutputStream());
    }

    @Override
    public void close() throws IOException {
        book.close();
    }
}
