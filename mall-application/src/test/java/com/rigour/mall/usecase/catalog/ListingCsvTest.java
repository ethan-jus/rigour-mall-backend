package com.rigour.mall.usecase.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ListingCsvTest {
    private static final String HEADER = "商品名称,品类,售卖价格,成本价,单位,供应商名称,库存,累计销量,商品状态,发布状态\r\n";

    private final ListingWorkbook workbook = new ListingWorkbook(mock(SystemDictionaries.class));

    @Test
    void preservesQuotedCommasQuotesAndLineBreaksAndReportsSpreadsheetRows() {
        String input = HEADER + "（示例行，导入前请删除）,台呢 / 台布,1280,680,卷,瑞森纺织,4,307,在售,TRUE\r\n"
                + "\r\n\"竞技台呢,\"\"赛事版\"\"\",台呢 / 台布,1280,680,卷,\"瑞森\r\n纺织\",4,307,待发布,FALSE\r\n"
                + "台呢-02,,,,,,,,在售,TRUE\r\n";
        for (Charset charset : new Charset[] {StandardCharsets.UTF_8, Charset.forName("GBK"), Charset.forName("GB18030")}) {
            var rows = workbook.read("商品.csv", input.getBytes(charset));
            assertThat(rows).hasSize(2);
            assertThat(rows.getFirst().rowNumber()).isEqualTo(4);
            assertThat(rows.getFirst().productReference()).isEqualTo("竞技台呢,\"赛事版\"");
            assertThat(rows.getFirst().patch().saleUnitMode()).isNull();
            assertThat(rows.getFirst().patch().status()).isEqualTo(ListingStatus.PENDING);
            assertThat(rows.getFirst().patch().published()).isFalse();
            assertThat(rows.getLast().rowNumber()).isEqualTo(5);
            assertThat(rows.getLast().patch().status()).isEqualTo(ListingStatus.ON_SALE);
            assertThat(rows.getLast().patch().published()).isTrue();
        }
    }

    @Test
    void rejectsFormulaCellsExtraDataAndInconsistentStatusPerRow() {
        String input = HEADER + "台呢, =1+1\n+123\n@SKU\n-123\n球杆,,,,,,,,,,多余数据\n"
                + "巧克粉,,,,,,,,待发布,是\n TIP-125M ";
        var rows = workbook.read("商品.csv", input.getBytes(StandardCharsets.UTF_8));
        assertThat(rows).hasSize(7);
        assertThat(rows.subList(0, 4)).allSatisfy(row -> assertThat(row.error()).contains("不能使用公式"));
        assertThat(rows.get(4).error()).contains("模板以外");
        assertThat(rows.get(5).error()).contains("商品状态与发布状态不一致");
        assertThat(rows.getLast().productReference()).isEqualTo("TIP-125M");
    }

    @Test
    void distinguishesMissingFieldsFromExplicitUnitAndPublicationChanges() {
        var retained = ListingWorkbook.patch("TIP", "盒", "", "", Map.of());
        assertThat(retained.saleUnitMode()).isNull();
        assertThat(retained.targetStatus(ListingStatus.ON_SALE)).isEqualTo(ListingStatus.ON_SALE);
        var unpublish = ListingWorkbook.patch("TIP", "整箱", "", "否", Map.of());
        assertThat(unpublish.saleUnitMode()).isEqualTo(SaleUnitMode.CASE);
        assertThat(unpublish.targetStatus(ListingStatus.ON_SALE)).isEqualTo(ListingStatus.PENDING);
        assertThat(unpublish.targetStatus(ListingStatus.OFF_SHELF)).isEqualTo(ListingStatus.OFF_SHELF);
        var publish = ListingWorkbook.patch("TIP", "单个", "", "已发布", Map.of());
        assertThat(publish.saleUnitMode()).isEqualTo(SaleUnitMode.SINGLE);
        assertThat(publish.targetStatus(ListingStatus.PENDING)).isEqualTo(ListingStatus.ON_SALE);
        assertThatThrownBy(() -> ListingWorkbook.patch("TIP", "", "在售", "FALSE", Map.of()))
                .isInstanceOf(BizException.class).hasMessageContaining("不一致");
        assertThatThrownBy(() -> ListingWorkbook.patch("TIP", "", "停售", "TRUE", Map.of()))
                .isInstanceOf(BizException.class).hasMessageContaining("不一致");
    }

    @Test
    void rejectsUnreadableFilesAndEmptyTemplatesWithoutReturningPartialResults() {
        for (String text : new String[] {"商品名称,库存\n皮头,10", HEADER, HEADER + "皮头\n\"无结尾引号", HEADER + "皮\0头"}) {
            assertThatThrownBy(() -> workbook.read("商品.csv", text.getBytes(StandardCharsets.UTF_8)))
                    .isInstanceOf(BizException.class);
        }
        byte[] corrupt = ("\uFEFF" + HEADER + "皮头").getBytes(StandardCharsets.UTF_8);
        corrupt[corrupt.length - 1] = (byte) 0xff;
        assertThatThrownBy(() -> workbook.read("商品.csv", corrupt)).isInstanceOf(BizException.class).hasMessageContaining("编码");
        byte[] xls = workbook.template();
        assertThatThrownBy(() -> workbook.read("商品.csv", xls)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> workbook.read("test.xlsx", xls)).isInstanceOf(BizException.class)
                .hasMessageContaining("有效 XLSX");
    }

    @Test
    void limitsCsvToFiveHundredNonEmptyRows() {
        String fiveHundred = HEADER + "\r\n球杆皮头\r\n".repeat(500);
        assertThat(workbook.read("商品.csv", fiveHundred.getBytes(StandardCharsets.UTF_8))).hasSize(500);
        assertThatThrownBy(() -> workbook.read("商品.csv", (fiveHundred + "最后一条").getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(BizException.class).hasMessageContaining("每次最多导入 500");
    }
}
