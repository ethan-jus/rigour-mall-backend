package com.rigour.mall.web.admin;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

/** 按行写入，保留单号前导零，不把业务内容解析为公式。 */
public final class ExcelExport implements AutoCloseable {
    public static final String MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private final HttpServletResponse response;
    private final SXSSFWorkbook book = new SXSSFWorkbook(100);
    private final Sheet sheet = book.createSheet("清单");
    private int index;

    public ExcelExport(HttpServletResponse response, String filename, String... header) {
        this.response = response;
        response.setContentType(MIME);
        response.setHeader("Content-Disposition", "attachment; filename=" + filename);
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

    @Override
    public void close() throws IOException {
        try (var workbook = book) {
            workbook.write(response.getOutputStream());
        }
    }
}
