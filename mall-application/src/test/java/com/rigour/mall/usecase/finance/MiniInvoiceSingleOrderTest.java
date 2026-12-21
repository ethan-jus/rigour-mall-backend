package com.rigour.mall.usecase.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.MiniInvoiceReads;
import com.rigour.mall.finance.api.invoice.MiniInvoiceRecord;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class MiniInvoiceSingleOrderTest {
    /** 异常读模型仅作为单元测试输入，不写入业务库。即使两行同人且金额吻合也不能返回。 */
    @Test
    void rejectsBrokenLinkEvenWhenOwnerAndSumMatchAndPreservesPage() {
        var buyers = mock(CheckoutBuyerReads.class);
        var reads = mock(MiniInvoiceReads.class);
        var invoices = mock(FinanceInvoices.class);
        var orders = mock(TradeOrderReads.class);
        var queries = new MiniInvoiceQueries(buyers, reads, invoices, orders, null, null, null, null);
        when(buyers.findActiveBuyer(1L)).thenReturn(new CheckoutBuyer(1L, "U1", null, null, 1));
        var bad = issued("KP1");
        var other = issued("KP2");
        when(reads.scan("U1", null, null, 0L, 100)).thenReturn(List.of(bad, other));
        when(reads.rows("U1", null, "KP1", 0L, 1)).thenReturn(List.of(bad));
        var a = new InvoiceAllocation("KP1", "DD1", BigDecimal.valueOf(60));
        var b = new InvoiceAllocation("KP1", "DD2", BigDecimal.valueOf(40));
        var c = new InvoiceAllocation("KP2", "DD3", BigDecimal.valueOf(100));
        when(invoices.allocations(List.of("KP1", "KP2"))).thenReturn(List.of(a, b, c));
        when(invoices.allocations(List.of("KP1"))).thenReturn(List.of(a, b));
        var heads = List.of(head("DD1"), head("DD2"), head("DD3"));
        when(orders.heads(anyList())).thenReturn(heads);
        var page = queries.page(1L, null, 1, 1);
        assertThat(page.total()).isOne();
        assertThat(page.items()).singleElement().satisfies(row -> {
            assertThat(row.requestNo()).isEqualTo("KP2");
            assertThat(row.orderNos()).containsExactly("DD3");
        });
        assertThat(queries.page(1L, null, 2, 1).items()).isEmpty();
        assertThatThrownBy(() -> queries.detail(1L, "KP1")).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.reason()).isEqualTo(FinanceError.INVOICE_APPLICATION_UNAVAILABLE));
        assertThatThrownBy(() -> queries.original(1L, "KP1")).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.reason()).isEqualTo(FinanceError.INVOICE_APPLICATION_UNAVAILABLE));
    }

    private OrderHead head(String no) {
        var result = mock(OrderHead.class);
        when(result.orderNo()).thenReturn(no);
        when(result.userNo()).thenReturn("U1");
        return result;
    }

    private MiniInvoiceRecord issued(String no) {
        return new MiniInvoiceRecord(1L, no, null, LocalDateTime.of(2026, 12, 1, 0, 0), "测试抬头",
                "VAT_NORMAL", null, null, BigDecimal.valueOf(100), InvoiceStatus.ISSUED, null, null, null,
                "test.pdf", null, "test-ref", 32);
    }
}
