package com.rigour.mall.usecase.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceQuery;
import com.rigour.mall.finance.api.invoice.InvoiceRow;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.supply.api.LedgerSupplier;
import com.rigour.mall.supply.api.LedgerSupplyReads;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

/** 以公开接口替身验证筛选后的批次边界，避免漏读尾单、按行查询供应商或全量展示未授权动作。 */
class PendingSupplierInvoicesTest {
    @Test
    void absentSupplierNamesKeepBusinessCodeSeparateFromTitle() {
        var invoices = mock(FinanceInvoices.class);
        var supply = mock(LedgerSupplyReads.class);
        var pending = new PendingSupplierInvoices(invoices, supply, mock(SystemDictionaries.class));
        var actor = new StaffPlatform.Actor(new StaffPlatform.Access(1, "qa", "测试", 1, false,
                List.of(), Set.of(), Set.of(), Map.of("invoicePending", StaffPlatform.Scope.ALL)), "127.0.0.1");
        when(invoices.pendingSupplier("AP1")).thenReturn(bill("AP1"));
        when(supply.suppliers(List.of("SUP"))).thenReturn(List.of(
                new LedgerSupplier("SUP", null, " ", null, "9%", null)));
        var row = pending.detail(actor, "AP1");
        assertThat(row.applicant()).isEqualTo("SUP");
        assertThat(row.title()).isNull();
        var query = new InvoiceQuery(InvoiceStatus.PENDING, "SUP", null, null);
        assertThat(pending.merge(actor, query, List.of(bill("AP1")), List.of())).isEmpty();
        when(supply.suppliers(List.of("SUP"))).thenReturn(List.of(
                new LedgerSupplier("SUP", "供应商全称", "简称", null, "9%", null)));
        var byAlias = new InvoiceQuery(InvoiceStatus.PENDING, "简称", null, null);
        assertThat(pending.merge(actor, byAlias, List.of(bill("AP1")), List.of())).isEmpty();
        var byTitle = new InvoiceQuery(InvoiceStatus.PENDING, "全称", null, null);
        assertThat(pending.merge(actor, byTitle, List.of(bill("AP1")), List.of()))
                .extracting(InvoiceView::applicant).containsExactly("简称");
    }

    @Test
    void filteredPageCrossesBatchWhileCountingEveryMatch() {
        var invoices = mock(FinanceInvoices.class);
        var supply = mock(LedgerSupplyReads.class);
        var subject = new PendingSupplierInvoices(invoices, supply, mock(SystemDictionaries.class));
        var actor = new StaffPlatform.Actor(new StaffPlatform.Access(1, "qa", "测试", 1, false,
                List.of(), Set.of(), Set.of(), Map.of("invoicePending", StaffPlatform.Scope.ALL)), "127.0.0.1");
        var all = LongStream.rangeClosed(0, 500).mapToObj(i -> bill("AP" + (1501 - i))).toList();
        var query = new InvoiceQuery(InvoiceStatus.PENDING, "全称", null, null);
        when(invoices.page(query, 0, 500)).thenReturn(all.subList(0, 500));
        when(invoices.page(query, 500, 500)).thenReturn(all.subList(500, 501));
        when(supply.suppliers(List.of("SUP"))).thenReturn(List.of(
                new LedgerSupplier("SUP", "供应商全称", "简称", null, "9%", "OTHER")));
        var queries = new InvoiceQueries(invoices, null, null, null, null, supply, subject, null);
        var result = queries.page(actor, InvoiceStatus.PENDING, "全称", "SUPPLIER_PAYABLE", null, 500, 1);
        var stats = result.stats();
        var page = result.items();
        assertThat(page).extracting(InvoiceView::requestNo).containsExactly("AP1002");
        assertThat(page).allMatch(row -> row.actions().isEmpty() && row.invoiceType() == null);
        assertThat(stats.supplierCount()).isEqualTo(501);
        assertThat(stats.totalAmount()).isEqualByComparingTo("55.11");
        assertThat(stats.taxRates()).containsExactly(new TaxRateCount("13%", 501));
        verify(supply, times(2)).suppliers(List.of("SUP"));
        var tail = queries.page(actor, InvoiceStatus.PENDING, "全称", null, null, 501, 1);
        assertThat(tail.items()).extracting(InvoiceView::requestNo).containsExactly("AP1001");
    }

    private InvoiceRow bill(String no) {
        return new InvoiceRow(no, null, "SUPPLIER_PAYABLE", "SUP", no, null, null, null,
                new BigDecimal("0.11"), null, "13%", InvoiceStatus.PENDING, null, null, null, 1,
                false, false, null, null, true);
    }
}
