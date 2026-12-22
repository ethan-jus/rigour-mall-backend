package com.rigour.mall.usecase.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceQuery;
import com.rigour.mall.finance.api.invoice.PendingSupplierInvoice;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.supply.api.LedgerSupplier;
import com.rigour.mall.supply.api.LedgerSupplyReads;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.math.BigDecimal;
import java.util.ArrayList;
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
        when(invoices.pendingSuppliers("AP1", null, 0, 1)).thenReturn(List.of(new PendingSupplierInvoice(1L, "AP1", "SUP",
                BigDecimal.ONE, true, null, "13%", 1, false)));
        when(supply.suppliers(List.of("SUP"))).thenReturn(List.of(
                new LedgerSupplier("SUP", null, " ", null, "9%", null)));
        var row = pending.detail(actor, "AP1");
        assertThat(row.applicant()).isEqualTo("SUP");
        assertThat(row.title()).isNull();
    }

    @Test
    void filteredPageCrossesBatchAndUsesLastIdWhileCountingEveryMatch() {
        var invoices = mock(FinanceInvoices.class);
        var supply = mock(LedgerSupplyReads.class);
        var subject = new PendingSupplierInvoices(invoices, supply, mock(SystemDictionaries.class));
        var actor = new StaffPlatform.Actor(new StaffPlatform.Access(1, "qa", "测试", 1, false,
                List.of(), Set.of(), Set.of(), Map.of("invoicePending", StaffPlatform.Scope.ALL)), "127.0.0.1");
        var all = LongStream.rangeClosed(0, 500).mapToObj(i -> new PendingSupplierInvoice(1501 - i,
                "AP" + (1501 - i), "SUP", new BigDecimal("0.11"), true, null, "13%", 1, false)).toList();
        when(invoices.pendingSuppliers(null, null, 0, 500)).thenReturn(all.subList(0, 500));
        when(invoices.pendingSuppliers(null, 1002L, 0, 500)).thenReturn(all.subList(500, 501));
        when(supply.suppliers(List.of("SUP"))).thenReturn(List.of(
                new LedgerSupplier("SUP", "供应商全称", "简称", null, "9%", "OTHER")));
        var page = new ArrayList<InvoiceView>();
        var query = new InvoiceQuery(InvoiceStatus.PENDING, "简称", null, null);
        var stats = InvoiceQueries.summarize(subject.page(actor, query, 499, 2, page::add), null);
        assertThat(page).extracting(InvoiceView::requestNo).containsExactly("AP1002", "AP1001");
        assertThat(page).allMatch(row -> row.actions().isEmpty() && row.invoiceType() == null);
        assertThat(stats.supplierCount()).isEqualTo(501);
        assertThat(stats.totalAmount()).isEqualByComparingTo("55.11");
        assertThat(stats.taxRates()).containsExactly(new TaxRateCount("13%", 501));
        verify(supply, times(2)).suppliers(List.of("SUP"));
    }
}
