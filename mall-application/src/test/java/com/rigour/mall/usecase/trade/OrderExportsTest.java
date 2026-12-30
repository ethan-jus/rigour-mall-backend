package com.rigour.mall.usecase.trade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.credit.api.AccountSettings;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Access;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.trade.view.OrderAmounts;
import com.rigour.mall.usecase.trade.view.OrderDetail;
import com.rigour.mall.usecase.trade.view.OrderGoods;
import com.rigour.mall.usecase.trade.view.OrderItemView;
import com.rigour.mall.usecase.trade.view.OrderListRow;
import com.rigour.mall.usecase.trade.view.OrderOverview;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class OrderExportsTest {
    private static final Actor STAFF = actor(Map.of("orders", Scope.ALL, "orders.export", Scope.ALL));
    private static final String NUMBER = "DD123456789012345678";
    private static final AccountSettings.Risk RISK = new AccountSettings.Risk("OVERDUE", true, 45, 60);
    private static final Map<String, Map<String, String>> LABELS = Map.of(
            "trade_order_discount_source", Map.of("NONE", "无折扣"),
            "trade_order_item_kind", Map.of("GIFT", "随单赠品"),
            "trade_order_pay_mode", Map.of("CREDIT", "账期支付"),
            "trade_order_payment_status", Map.of("PAID", "已支付"),
            "finance_invoice_status", Map.of("ISSUED", "已开票"),
            "trade_credit_due_status", Map.of("NOT_DUE", "未到期", "SETTLED", "已结清", "OVERDUE", "已逾期",
                    "FOLLOW_UP", "跟进", "CONTROL", "管控", "LEGAL_REVIEW", "人工评估"));
    private final ManageOrderQueries queries = mock(ManageOrderQueries.class);
    private final PaymentTerms terms = mock(PaymentTerms.class);
    private final SystemDictionaries dictionaries = mock(SystemDictionaries.class);
    private final OrderExports service = new OrderExports(queries, dictionaries, terms);

    private static Actor actor(Map<String, Scope> permissions) {
        return new Actor(new Access(1L, "staff", "测试", 1L, false, List.of(), Set.of(), Set.of(), permissions), null);
    }

    @Test
    void requiresQueryAndExportBeforeReadingAnyBusinessData() {
        for (String grant : List.of("orders", "orders.export")) {
            var restricted = actor(Map.of(grant, Scope.ALL));
            assertThatThrownBy(() -> service.prepare(restricted, null, null)).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> service.prepare(restricted, null, NUMBER)).isInstanceOf(BizException.class);
        }
        verifyNoInteractions(queries, terms, dictionaries);
    }

    @Test
    void listSummaryCountsSaleRowsInsteadOfUnits() {
        assertThat(OrderExports.goodsLabel(new OrderGoods("球拍", 12, "件", null, 2))).isEqualTo("球拍 等 2 项");
        assertThat(OrderExports.goodsLabel(new OrderGoods("球拍", 12, "件", null, 1))).isEqualTo("球拍");
    }

    @Test
    void warningUsesActualDueDateAndConfiguredRiskBasis() {
        var today = LocalDate.of(2026, 7, 1);
        assertThat(OrderExports.warning(credit("UNPAID", today, "PENDING_SIGN"), today, RISK, 3, LABELS)).isEqualTo("—");
        assertThat(OrderExports.warning(credit("PAID", today.minusDays(91)), today, RISK, 3, LABELS)).endsWith("已结清");
        assertThat(OrderExports.warning(credit("CANCELED", today), today, RISK, 3, LABELS)).isEqualTo("—");
        assertThat(OrderExports.warning(credit("UNPAID", null), today, RISK, 3, LABELS)).isEqualTo("—");
        assertThat(OrderExports.warning(credit("UNPAID", today), today, RISK, 3, LABELS)).endsWith("到期提醒 今日到期");
        assertThat(OrderExports.warning(credit("UNPAID", today.plusDays(3)), today, RISK, 3, LABELS))
                .endsWith("到期提醒 剩 3 天");
        assertThat(OrderExports.warning(credit("UNPAID", today.plusDays(4)), today, RISK, 3, LABELS))
                .endsWith("未到期 剩 4 天");
        assertThat(OrderExports.warning(credit("UNPAID", today.minusDays(1)), today, RISK, 3, LABELS))
                .endsWith("已逾期 1 天");
        assertThat(OrderExports.warning(credit("UNPAID", today.minusDays(45)), today, RISK, 3, LABELS)).contains("跟进");
        assertThat(OrderExports.warning(credit("UNPAID", today.minusDays(60)), today, RISK, 3, LABELS)).contains("管控");
        var aging = new AccountSettings.Risk("AGING", true, 45, 60);
        assertThat(OrderExports.warning(credit("UNPAID", today.plusDays(1)), today, RISK, 0, LABELS))
                .endsWith("未到期 剩 1 天");
        assertThat(OrderExports.warning(credit("UNPAID", today), today, RISK, 0, LABELS))
                .endsWith("今日到期").doesNotContain("到期提醒");
        assertThat(OrderExports.warning(credit("UNPAID", today.plusDays(3)), today, aging, 3, LABELS))
                .contains("到期提醒 剩 3 天", "内部风控 · 管控");
        assertThat(OrderExports.warning(credit("UNPAID", today.minusDays(90)), today, aging, 0, LABELS))
                .contains("已逾期 90 天", "人工评估");
        assertThat(OrderExports.warning(credit("UNPAID", today.minusDays(30)), today, aging, 3, LABELS)).contains("管控");
        assertThat(OrderExports.warning(credit("UNPAID", today.minusDays(90)), today, aging, 3, LABELS)).contains("人工评估");
    }

    @Test
    void streamsAcrossBatchesWithOneDictionaryAndRiskSnapshot() throws IOException {
        var criteria = new OrderListCriteria(NUMBER, null, null, null, null, null, null, false, 1, 100);
        var filters = new OrderReadFilters(NUMBER, List.of(), List.of(), null, null, null, null, null, null, null);
        var cursor = LocalDateTime.of(2026, 5, 1, 0, 0);
        var row = credit("PAID", LocalDate.of(2026, 5, 8));
        var anomaly = credit("PAID", LocalDate.of(2026, 5, 8), "RELEASED", "缺少有效收款记录");
        when(queries.filters(criteria)).thenReturn(filters);
        when(queries.exportBatch(STAFF, filters, false, null, 0)).thenReturn(
                new OrderExportBatch(Collections.nCopies(100, anomaly), cursor, 20, true));
        when(queries.exportBatch(STAFF, filters, false, cursor, 20)).thenReturn(new OrderExportBatch(List.of(row), null, 0, false));
        when(terms.read()).thenReturn(new AccountSettings(1, false, null, 1, "COD", List.of(), RISK));
        when(dictionaries.orderLabels()).thenReturn(LABELS);
        try (var file = service.prepare(STAFF, criteria, null); var workbook = read(file)) {
            assertThat(file.rowCount()).isEqualTo(101);
            var first = workbook.getSheetAt(0).getRow(1);
            assertThat(first.getCell(12).getStringCellValue()).isEqualTo("—");
            var last = workbook.getSheetAt(0).getRow(101);
            assertThat(first.getLastCellNum()).isEqualTo(last.getLastCellNum());
            assertThat(last.getCell(0).getStringCellValue()).isEqualTo(NUMBER);
            assertThat(last.getCell(3).getStringCellValue()).isEqualTo("=测试商品");
            assertThat(last.getCell(9).getStringCellValue()).isEqualTo("账期支付");
            assertThat(last.getCell(10).getStringCellValue()).isEqualTo("已支付");
            assertThat(last.getCell(12).getStringCellValue()).contains("2026-05-08", "已结清");
            assertThat(last.getCell(5).getStringCellValue()).isEqualTo("无折扣");
            assertThat(last.getCell(7).getStringCellValue()).isEqualTo("甲仓、乙仓");
            assertThat(last.getCell(11).getStringCellValue()).isEqualTo("已开票");
        }
        verify(terms).read();
        verify(dictionaries).orderLabels();
    }

    @Test
    void keepsBaseUnitsGiftAndActualPayableInOneDetailSheet() throws IOException {
        var order = new OrderOverview(NUMBER, Instant.EPOCH, null, "PERSONAL", null, null, "CASH",
                null, null, List.of("VIEW_ORDER", "EXPORT_ORDER"), 1, null, null, "PAID", null, null);
        var item = new OrderItemView(null, "商品", "耗材", "001", "0002", "蓝", new BigDecimal("12.50"), 24,
                "盒", 10000, BigDecimal.ZERO, new BigDecimal("300"), List.of("供应商甲"), List.of("甲仓", "乙仓"),
                "SALE", null, "1", null, null, null, null, new OrderItemView.OrderSaleSnapshot("CASE", "箱", 2, new BigDecimal("150"), 12));
        var gift = new OrderItemView(null, "礼品", null, null, "0003", null, BigDecimal.ZERO, 1, "盒", null,
                null, BigDecimal.ZERO, List.of(), List.of("丙仓"), "GIFT", null, "1", null, null, null, null, null);
        var amounts = new OrderAmounts(null, null, null, null, new BigDecimal("303"), null);
        when(queries.detail(STAFF, NUMBER, null)).thenReturn(new OrderDetail(order, null, null, null, List.of(item, gift),
                amounts, null, null, null, null, List.of(), List.of(), List.of(), List.of(), null, null));
        when(dictionaries.orderLabels()).thenReturn(LABELS);
        try (var file = service.prepare(STAFF, null, NUMBER); var workbook = read(file)) {
            assertThat(file.rowCount()).isEqualTo(2);
            var sheet = workbook.getSheetAt(0);
            var first = sheet.getRow(1);
            assertThat(first.getCell(2).getStringCellValue()).isEqualTo("001");
            assertThat(first.getCell(3).getStringCellValue()).isEqualTo("0002");
            assertThat(first.getCell(6).getStringCellValue()).isEqualTo("供应商甲");
            assertThat(first.getCell(7).getNumericCellValue()).isEqualTo(12.5);
            assertThat(first.getCell(8).getNumericCellValue()).isEqualTo(24);
            assertThat(new DataFormatter(Locale.CHINA).formatCellValue(first.getCell(8))).isEqualTo("24 盒");
            assertThat(first.getCell(11).getStringCellValue()).isEqualTo("甲仓、乙仓");
            assertThat(sheet.getRow(2).getCell(1).getStringCellValue()).isEqualTo("【随单赠品】礼品");
            assertThat(sheet.getRow(2).getCell(11).getStringCellValue()).isEqualTo("丙仓");
            assertThat(sheet.getRow(3).getCell(10).getNumericCellValue()).isEqualTo(303);
        }
        verifyNoInteractions(terms);
    }

    private static OrderListRow credit(String payment, LocalDate due) {
        return credit(payment, due, "RELEASED");
    }

    private static OrderListRow credit(String payment, LocalDate due, String stage) {
        return credit(payment, due, stage, null);
    }

    private static OrderListRow credit(String payment, LocalDate due, String stage, String warning) {
        return new OrderListRow(NUMBER, Instant.parse("2026-04-30T16:00:00Z"), "俱乐部", "买家",
                new OrderGoods("=测试商品", 1, "件", null, 1), BigDecimal.ONE, "CREDIT", 10000, "NONE",
                BigDecimal.ONE, List.of("甲仓", "乙仓"), null, InvoiceStatus.ISSUED, List.of(), 1,
                null, null, payment, stage, "COD", 7, due, null, warning);
    }

    private static XSSFWorkbook read(OrderExportFile file) throws IOException {
        var bytes = new ByteArrayOutputStream();
        file.writeTo(bytes);
        return new XSSFWorkbook(new ByteArrayInputStream(bytes.toByteArray()));
    }
}
