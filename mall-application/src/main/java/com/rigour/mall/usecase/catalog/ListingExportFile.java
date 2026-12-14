package com.rigour.mall.usecase.catalog;

import java.io.IOException;
import java.io.OutputStream;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

/** 已生成的在售商品工作簿及实际行数，关闭时清理工作簿临时文件。 */
public final class ListingExportFile implements AutoCloseable {
    private final SXSSFWorkbook workbook;
    private final long rowCount;

    ListingExportFile(SXSSFWorkbook workbook, long rowCount) {
        this.workbook = workbook;
        this.rowCount = rowCount;
    }

    /** @return 所有工作表的数据行数量，不含表头。 */
    public long rowCount() {
        return rowCount;
    }

    /** 将完整工作簿写入目标流，流由调用方管理。 */
    public void writeTo(OutputStream output) throws IOException {
        workbook.write(output);
    }

    @Override
    public void close() throws IOException {
        workbook.close();
    }
}
