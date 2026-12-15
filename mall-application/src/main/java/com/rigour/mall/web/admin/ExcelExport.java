package com.rigour.mall.web.admin;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

/** 按行写入，保留单号前导零，不把业务内容解析为公式。 */
public final class ExcelExport implements AutoCloseable {
    public static final String MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private final SXSSFWorkbook book = new SXSSFWorkbook(100);
    private final Sheet sheet = book.createSheet("清单");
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
