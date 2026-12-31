package com.rigour.mall.usecase.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.customer.api.OrderClubIdentity;
import com.rigour.mall.customer.api.OrderClubReads;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceGroup;
import com.rigour.mall.finance.api.invoice.InvoiceQuery;
import com.rigour.mall.finance.api.invoice.InvoiceRow;
import com.rigour.mall.identity.api.OrderBuyerIdentity;
import com.rigour.mall.identity.api.OrderIdentityReads;
import com.rigour.mall.identity.api.StaffPlatform;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class InvoiceApplicantTest {
    private final FinanceInvoices invoices = mock(FinanceInvoices.class);
    private final OrderClubReads clubs = mock(OrderClubReads.class);
    private final OrderIdentityReads buyers = mock(OrderIdentityReads.class);
    private final InvoiceQueries queries = new InvoiceQueries(invoices, null, clubs, buyers, null, null, null, null);
    private final StaffPlatform.Actor actor = new StaffPlatform.Actor(new StaffPlatform.Access(1, "qa", "测试", 1,
            false, List.of(), Set.of(), Set.of(), Map.of("invoiceDone", StaffPlatform.Scope.ALL,
                    "invoiceDone.export", StaffPlatform.Scope.ALL)), "127.0.0.1");

    @Test
    void applicantFallsBackToBusinessCodeWithoutMixingClubAndPersonalNames() {
        var rows = List.of(row("KP1", "U1", null), row("KP2", "U2", null), row("KP3", "U3", null),
                row("KP4", "U1", "U3"), row("KP5", "U1", "C4"), row("KP6", "U5", null));
        var filter = new InvoiceQuery(InvoiceStatus.ISSUED, null, null, null);
        when(invoices.groups(filter)).thenReturn(List.of(new InvoiceGroup("MERCHANT_ORDER", "0%", 6, BigDecimal.valueOf(6))));
        when(invoices.page(filter, 0, 20)).thenReturn(rows);
        when(invoices.page(filter, 0, 500)).thenReturn(rows);
        when(buyers.buyers(anyList())).thenReturn(List.of(new OrderBuyerIdentity("U1", 1, null, null),
                new OrderBuyerIdentity("U2", 2, "  ", null), new OrderBuyerIdentity("U3", 3, "个人会员", null)));
        when(clubs.clubs(anyList())).thenReturn(List.of(new OrderClubIdentity("U3", 1, "俱乐部", null),
                new OrderClubIdentity("C4", 2, " ", null)));
        var expected = List.of("U1", "U2", "个人会员", "俱乐部", "C4", "U5");
        var page = queries.page(actor, InvoiceStatus.ISSUED, null, null, null, 1, 20);
        assertThat(page.items()).extracting(InvoiceView::applicant).containsExactlyElementsOf(expected);
        var exported = new ArrayList<InvoiceView>();
        assertThat(queries.exportRows(actor, filter, exported::add)).isEqualTo(rows.size());
        assertThat(exported).extracting(InvoiceView::applicant).containsExactlyElementsOf(expected);
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            when(invoices.find(row.requestNo())).thenReturn(row);
            var detail = queries.detail(actor, row.requestNo());
            assertThat(detail.applicant()).isEqualTo(expected.get(i));
            assertThat(detail.title()).isEqualTo("票面抬头");
        }
    }

    private InvoiceRow row(String request, String user, String club) {
        return new InvoiceRow(request, LocalDateTime.of(2026, 12, 1, 0, 0), "MERCHANT_ORDER",
                club == null ? user : club, null, "票面抬头", null, null, BigDecimal.ONE, "VAT_NORMAL", "0%",
                InvoiceStatus.ISSUED, request, null, null, 1, false, false, user, club, false);
    }
}
