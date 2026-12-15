package com.rigour.mall.usecase.trade;

import java.io.IOException;
import java.io.OutputStream;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

/**
 * 已准备好的导出工作簿，写出后必须关闭临时资源。
 *
 * @param workbook 本次导出的工作簿。
 * @param rowCount 不含表头的数据行数。
 */
public record OrderExportFile(SXSSFWorkbook workbook, long rowCount) implements AutoCloseable {
    public void writeTo(OutputStream output) throws IOException {
        workbook.write(output);
    }

    @Override
    public void close() throws IOException {
        workbook.close();
    }
}
