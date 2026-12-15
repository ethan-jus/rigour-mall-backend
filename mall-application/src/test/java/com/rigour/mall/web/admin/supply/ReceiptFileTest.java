package com.rigour.mall.web.admin.supply;

import com.rigour.mall.foundation.BizException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReceiptFileTest {
    private static final String HEADER = "\uFEFFSKU编码,单位,数量\n";

    @Test
    void csvKeepsQuotedFieldsAndLimitsTheWholeBatch() {
        var row = "\"SKU,001\",箱,12\n";
        var rows = csv(HEADER + row.repeat(500));
        assertThat(rows).hasSize(500);
        assertThat(rows.getFirst()).isEqualTo(new ReceiptFile.Line(2, "SKU,001", "BOX", 12));
        assertThatThrownBy(() -> csv(HEADER + row.repeat(501))).isInstanceOf(BizException.class);
        for (String invalid : new String[]{"A,箱,1.5", "B,件,0", "B,件,2147483648", "C,袋,1", "D,件,2,3"}) {
            assertThatThrownBy(() -> csv(HEADER + row + invalid)).isInstanceOf(BizException.class);
        }
        assertThatThrownBy(() -> csv("商品,单位,数量\n" + row)).isInstanceOf(BizException.class);
    }

    private java.util.List<ReceiptFile.Line> csv(String content) {
        return ReceiptFile.parse("stock.csv", content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void excelPreservesSkuZerosAndRejectsFormulasInBothFormats() throws IOException {
        try (var old = new HSSFWorkbook(); var current = new XSSFWorkbook()) {
            check(old, "入库.xls");
            check(current, "入库.xlsx");
        }
    }

    private void check(Workbook book, String file) throws IOException {
        var sheet = book.createSheet();
        var header = sheet.createRow(0);
        header.createCell(0).setCellValue("SKU编码");
        header.createCell(1).setCellValue("单位");
        header.createCell(2).setCellValue("数量");
        var row = sheet.createRow(1);
        row.createCell(0).setCellValue("0012");
        row.createCell(1).setCellValue("件");
        var qty = row.createCell(2);
        qty.setCellValue(7);
        var bytes = new ByteArrayOutputStream();
        book.write(bytes);
        assertThat(ReceiptFile.parse(file, bytes.toByteArray()))
                .containsExactly(new ReceiptFile.Line(2, "0012", "PIECE", 7));
        var sku = row.getCell(0);
        var style = book.createCellStyle();
        style.setDataFormat(book.createDataFormat().getFormat("0000"));
        sku.setCellStyle(style);
        sku.setCellValue(12);
        bytes.reset();
        book.write(bytes);
        assertThatThrownBy(() -> ReceiptFile.parse(file, bytes.toByteArray()))
                .isInstanceOf(BizException.class).hasMessageContaining("SKU").hasMessageContaining("文本");
        sku.setCellValue("0012");
        bytes.reset();
        qty.setCellFormula("3+4");
        book.write(bytes);
        assertThatThrownBy(() -> ReceiptFile.parse(file, bytes.toByteArray()))
                .isInstanceOf(BizException.class).hasMessageContaining("公式");
    }
}
