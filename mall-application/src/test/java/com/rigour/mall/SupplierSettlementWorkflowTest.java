package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.ledger.PurchaseSettlement;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.supply.api.LedgerPurchase;
import com.rigour.mall.supply.api.LedgerSupplier;
import com.rigour.mall.supply.api.LedgerSupplyReads;
import com.rigour.mall.supply.api.SupplierDirectory;
import com.rigour.mall.usecase.finance.ledger.SupplierSettlements;
import com.rigour.mall.integration.cos.FinanceObjectStorage;
import com.rigour.mall.usecase.finance.InvoiceCommands;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 仅替换上游验收、供应商档案和文件存储，真实建账、进项查询、付款余额和并发重放。 */
class SupplierSettlementWorkflowTest extends AdminHttpTestSupport {
    @MockitoBean LedgerSupplyReads supply;
    @MockitoBean SupplierDirectory directory;
    @MockitoBean FinanceObjectStorage storage;
    @Autowired InvoiceCommands commands;
    @Autowired PlatformTransactionManager transactions;
    @Autowired SupplierSettlements settlements;
    @Autowired StaffPlatform staff;

    private PurchaseSettlement form(String no, String receipt, String amount, boolean pending) {
        return new PurchaseSettlement(no, receipt, "SUP-A", 3, new BigDecimal(amount),
                LocalDate.of(2030, 3, 1), "月结 30 天", "13%", "增值税专用发票", pending);
    }

    private StaffPlatform.Actor without(String... excluded) {
        var current = staff.access("developer");
        var permissions = new java.util.HashMap<>(current.permissions());
        for (var code : excluded) permissions.remove(code);
        return new StaffPlatform.Actor(new StaffPlatform.Access(current.id(), current.username(), current.name(),
                current.epoch(), false, current.roles(), current.units(), current.enabledWarehouseUnits(), permissions), "127.0.0.1");
    }

    @Test
    void confirmedReceiptOpensExactlyOneBillAndDoesNotPayOrCreateAnInvoice() throws Exception {
        var admin = new Browser();
        admin.login("developer", BOOTSTRAP, 200);
        var actor = new StaffPlatform.Actor(staff.access("developer"), "127.0.0.1");
        var input = form("JS1", "YS1", "115.01", true);
        var options = List.of(new SupplierDirectory.SupplierOption(1, "SUP-A", "器材供应商", "器材"));
        when(supply.suppliers(List.of("SUP-A"))).thenReturn(List.of(
                new LedgerSupplier("SUP-A", "器材供应商", "器材", "月结 30 天", "13%", "增值税专用发票")));
        assertThatThrownBy(() -> settlements.confirm(actor, input)).isInstanceOf(BizException.class);
        when(supply.purchases(List.of("YS1"))).thenReturn(List.of(new LedgerPurchase("YS1", null, "测试球", 3)));
        assertThatThrownBy(() -> settlements.confirm(actor, input)).isInstanceOf(BizException.class);
        when(directory.activeOptions()).thenReturn(options);
        when(supply.purchases(List.of("YS2"))).thenReturn(List.of(new LedgerPurchase("YS2", "SUP-B", "测试球", 3)));
        assertThatThrownBy(() -> settlements.confirm(actor, form("JS1", "YS2", "115.01", true)))
                .isInstanceOf(BizException.class);
        when(supply.purchases(List.of("YS2"))).thenReturn(List.of(new LedgerPurchase("YS2", "SUP-A", "测试球", 2)));
        assertThatThrownBy(() -> settlements.confirm(actor, form("JS1", "YS2", "115.01", true)))
                .isInstanceOf(BizException.class);
        for (String bad : List.of("0", "-1", "1.001", "10000000000000000")) {
            assertThatThrownBy(() -> settlements.confirm(actor, form("JS1", "YS1", bad, true)))
                    .isInstanceOf(BizException.class);
        }
        for (String missing : List.of("payables", "payables.confirm")) {
            var denied = without(missing);
            assertThatThrownBy(() -> settlements.confirm(denied, input))
                    .isInstanceOf(BizException.class).hasMessageContaining("财务账款权限");
        }
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            assertThat(settlements.confirm(actor, input).created()).isTrue();
            tx.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_supplier_settlement", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_supplier_payable", Long.class)).isZero();
        var barrier = new CyclicBarrier(2);
        Callable<PurchaseSettlement.Result> submit = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return settlements.confirm(actor, input);
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(submit);
            var right = executor.submit(submit);
            var a = left.get(15, TimeUnit.SECONDS);
            var b = right.get(15, TimeUnit.SECONDS);
            assertThat(a.created()).isNotEqualTo(b.created());
            assertThat(a.payableNo()).isEqualTo(b.payableNo());
        }
        var replay = settlements.confirm(actor, form("JS1", "YS1", "115.010", true));
        assertThat(replay.created()).isFalse();
        var bill = replay.payableNo();
        assertThat(bill).matches("AP[0-9]+");
        when(supply.purchases(List.of("YS2"))).thenReturn(List.of(
                new LedgerPurchase("YS2", "SUP-A", "球杆", 2), new LedgerPurchase("YS2", "SUP-A", "球", 1)));
        for (var conflict : List.of(form("JS2", "YS1", "115.01", true), form("JS1", "YS2", "115.01", true),
                form("JS1", "YS1", "115.02", true), form("JS1", "YS1", "115.01", false))) {
            assertThatThrownBy(() -> settlements.confirm(actor, conflict)).isInstanceOf(BizException.class);
        }
        var other = settlements.confirm(actor, form("JS2", "YS2", "25.00", false));
        assertThat(other.created()).isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM finance_supplier_payable
                WHERE (payable_no=? AND invoice_pending_at=created_at)
                   OR (payable_no=? AND invoice_pending_at IS NULL)
                """, Long.class, bill, other.payableNo())).isEqualTo(2);
        var url = "finance/invoices?businessType=SUPPLIER_PAYABLE&status=";
        var waiting = admin.read(url + "PENDING");
        assertThat(waiting.path("total").asInt()).isOne();
        assertThat(waiting.at("/items/0/payableNo").asString()).isEqualTo(bill);
        assertThat(waiting.at("/items/0/totalAmount").decimalValue()).isEqualByComparingTo("115.01");
        assertThat(waiting.at("/stats/totalAmount").decimalValue()).isEqualByComparingTo("115.01");
        assertThat(admin.read(url + "ISSUED").path("total").asInt()).isZero();
        assertThat(admin.read("finance/payables/" + bill).at("/account/invoiceStatus").asString()).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_supplier_settlement", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT SUM(payable_amount) FROM finance_supplier_payable", BigDecimal.class))
                .isEqualByComparingTo("140.01");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_supplier_payment", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_supplier_invoice", Long.class)).isZero();
        when(storage.upload(anyString(), anyString(), anyString(), anyLong(), any()))
                .thenReturn("local/invoice/" + UUID.randomUUID() + ".pdf");
        when(storage.sign(anyString())).thenReturn("https://test.invalid/invoice");
        String data = "%PDF-1.7\n" + " ".repeat(4096) + "%%EOF\r\n";
        var file = new MockMultipartFile("file", "invoice.pdf", "application/pdf",
                data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var key = UUID.randomUUID().toString();
        var issued = commands.issue(actor, bill, key, file, 1, null, null);
        assertThat(commands.issue(actor, bill, key, file, 1, null, null)).isEqualTo(issued);
        assertThat(settlements.confirm(actor, input)).isEqualTo(replay);
        assertThat(admin.read(url + "PENDING").path("total").asInt()).isZero();
        assertThat(admin.read(url + "ISSUED").at("/items/0/payableNo").asString()).isEqualTo(bill);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_supplier_invoice", Long.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_supplier_payment", Long.class)).isZero();
    }
}
