package com.rigour.mall.web.admin.masterdata;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.tabular.ImportColumns;
import com.rigour.mall.foundation.tabular.WorkbookArchive;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

final class WorkbookReader {
    private WorkbookReader() {}

    static List<ImportColumns.Row> read(ImportColumns columns, byte[] bytes) {
        WorkbookArchive.verify(bytes, 16L * 1024 * 1024, WorkbookReader::invalid);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            if (book.getNumberOfSheets() != 1 || book.getSheetAt(0).getLastRowNum() > 500) {
                throw BizException.badRequest("仅支持单个工作表，最多 500 行数据");
            }
            var sheet = book.getSheetAt(0);
            int width = columns.headers().size();
            if (!columns.headers().equals(values(sheet.getRow(0), width))) {
                throw BizException.badRequest("表头不匹配，请下载对应模板并保留首行");
            }
            var rows = new ArrayList<ImportColumns.Row>();
            for (var row : sheet) {
                if (row.getRowNum() == 0) {
                    continue;
                }
                var data = values(row, width);
                if (!data.stream().allMatch(String::isEmpty)) {
                    rows.add(columns.bind(row.getRowNum() + 1, data));
                }
            }
            if (rows.isEmpty()) {
                throw BizException.badRequest("没有可导入的数据行");
            }
            return rows;
        } catch (BizException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw invalid();
        }
    }

    private static BizException invalid() {
        return BizException.badRequest("无法读取文件，请使用未加密、无宏及外部引用的 xlsx 模板");
    }

    private static List<String> values(Row row, int width) {
        var data = new ArrayList<>(Collections.nCopies(width, ""));
        if (row == null) {
            return data;
        }
        for (var cell : row) {
            if (cell.getCellType() == CellType.BLANK) {
                continue;
            }
            if (cell.getColumnIndex() >= width || cell.getCellType() != CellType.STRING
                    && cell.getCellType() != CellType.NUMERIC) {
                throw BizException.badRequest("第 " + (row.getRowNum() + 1) + " 行，请勿增加列、填写公式或错误值");
            }
            if (cell.getCellType() == CellType.STRING) {
                data.set(cell.getColumnIndex(), cell.getStringCellValue().strip());
                continue;
            }
            // Excel 数值只有 15 位有效数字，长编码可能已被舍入，不能用舍入后的值建档。
            var number = BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros();
            if (number.precision() > 15 || number.precision() - number.scale() > 15) {
                throw BizException.badRequest("第 " + (row.getRowNum() + 1) + " 行，第 " + (cell.getColumnIndex() + 1)
                        + " 列数字过长，请按文本重新填写原值");
            }
            data.set(cell.getColumnIndex(), number.toPlainString());
        }
        return data;
    }
}
