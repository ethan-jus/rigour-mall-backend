package com.rigour.mall.web.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

class FinanceExcelExportTest {
    @Test
    void keepsDatesSortableMoneySummableAndIdentifiersLiteralAcrossStreamedRows() throws Exception {
        var response = new MockHttpServletResponse();
        var local = LocalDateTime.of(2026, 1, 2, 12, 27, 15, 306743000);
        try (var sheet = new ExcelExport("登记时间", "金额", "税率", "号码", "抬头", "历史金额")) {
            sheet.widths(26, 22, 14, 30, 36, 26);
            for (int i = 0; i < 501; i++) {
                sheet.dataRow(local, new BigDecimal("18.80"), ExcelExport.percent("13%"),
                        "00123456789012345678", "=1+2", new BigDecimal("1234567890123456.78"));
            }
            sheet.dataRow(null, BigDecimal.ZERO, ExcelExport.percent("历史税率"));
            sheet.dataRow(null, null, ExcelExport.percent(null));
            sheet.dataRow(null, null, ExcelExport.percent("1.5%"));
            sheet.write(response, "finance.xlsx");
        }
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            var sheet = book.getSheetAt(0);
            for (int index : new int[]{1, 101, 501}) {
                var row = sheet.getRow(index);
                assertThat(row.getCell(0).getLocalDateTimeCellValue()).isEqualTo(local.withNano(0));
                assertThat(row.getCell(1).getNumericCellValue()).isEqualTo(18.8);
                assertThat(row.getCell(2).getNumericCellValue()).isEqualTo(0.13);
                assertThat(row.getCell(2).getCellStyle().getDataFormatString()).isEqualTo("0%");
                assertThat(row.getCell(3).getStringCellValue()).isEqualTo("00123456789012345678");
                assertThat(row.getCell(4).getStringCellValue()).isEqualTo("=1+2");
                assertThat(row.getCell(5).getStringCellValue()).isEqualTo("1234567890123456.78");
            }
            assertThat(sheet.getRow(502).getCell(2).getStringCellValue()).isEqualTo("历史税率");
            assertThat(sheet.getRow(503).getCell(2).getCellType()).isEqualTo(CellType.BLANK);
            assertThat(sheet.getRow(504).getCell(2).getNumericCellValue()).isEqualTo(0.015);
            assertThat(book.getNumCellStyles()).isLessThan(15);
        }
    }
}
