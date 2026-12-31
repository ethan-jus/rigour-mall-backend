package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.integration.cos.FinanceObjectStorage;
import com.rigour.mall.finance.api.ledger.PayableTerms;
import com.rigour.mall.usecase.finance.InvoiceCommands;
import com.rigour.mall.usecase.finance.InvoiceQueries;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;

/** 容器 MySQL、Redis 和真实管理端 HTTP。外部私桶在本地测试用替身。 */
class FinanceInvoiceWorkflowTest extends AdminHttpTestSupport {
    private static final String BASE = "finance/invoices";
    private static final InvoiceProfile PROFILE = new InvoiceProfile("台球俱乐部", null, null, "VAT_NORMAL", null);
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private static final String SALES_NUMBER = "0123456789".repeat(10);
    private static final String SUPPLIER_NUMBER = "26001234567890123456";
    private final HttpClient http = HttpClient.newHttpClient();
    @Autowired InvoiceCommands commands;
    @Autowired com.rigour.mall.usecase.finance.InvoiceEligibility eligibility;
    @Autowired com.rigour.mall.trade.api.TradeOrderReads tradeReads;
    @Autowired com.rigour.mall.usecase.finance.InvoiceReversalReceipts redReceipts;
    @Autowired com.rigour.mall.finance.api.ledger.FinanceLedgers ledgers;
    @Autowired org.springframework.context.ApplicationEventPublisher events;
    @Autowired org.springframework.transaction.support.TransactionTemplate transactions;
    @Autowired InvoiceQueries queries;
    @Autowired StaffPlatform staff;
    @MockitoBean FinanceObjectStorage storage;
    @MockitoSpyBean FinanceInvoices invoices;

    @Test
    void financeVisibilityButtonsAreRegisteredUnderTheirMenuWithoutGrantingWrites() {
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(m.code, '/', p.code)
                  FROM iam_permission p JOIN iam_permission m ON m.id = p.parent_id
                 WHERE p.id BETWEEN 2316 AND 2320 AND p.deleted = 0 AND p.scope_kind = 'GLOBAL'
                 ORDER BY p.id
                """, String.class)).containsExactly("receivables/receivables.edit", "receivables/receivables.delete",
                "payables/payables.edit", "payables/payables.delete", "invoiceDone/invoiceDone.delete");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM iam_role_grant WHERE permission_id BETWEEN 2316 AND 2320
                """, Integer.class)).isZero();
    }

    @Test
    void fullCollectionAllowsOneRequestAndOneValidDocument() throws Exception {
        seed();
        var admin = new Browser();
        assertThat(admin.get(BASE + "?status=PENDING").statusCode()).isEqualTo(401);
        String token = admin.write("POST", "auth/login", Map.of("username", "developer", "password", BOOTSTRAP), 200)
                .get("accessToken").asString();
        admin.login("developer", BOOTSTRAP, 200);
        admin.write("GET", BASE + "?status=NOT_APPLIED", null, 400);
        admin.write("GET", BASE + "?status=PENDING&size=101", null, 400);
        assertThatThrownBy(() -> apply("early")).isInstanceOf(BizException.class)
                .hasMessage("微信支付结果尚未确认，请稍后再申请开票");
        collect();
        // 已有收款单仍要核对原微信流水，避免仅凭已收状态开票。
        assertThatThrownBy(() -> apply("missing-payment")).isInstanceOf(BizException.class).hasMessageContaining("微信到账");
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                VALUES(3798,'ZF3798','DD3793','WECHAT','WX-INV',180,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 2 MINUTE,1)
                """);
        var no = apply("accepted");
        assertThat(apply("accepted")).isEqualTo(no);
        assertThatThrownBy(() -> apply("again")).isInstanceOf(BizException.class)
                .hasMessage("该订单已申请开票，请勿重复申请");
        String path = BASE + "/" + no;
        assertThat(admin.read(BASE + "?status=PENDING&keyword=" + no).at("/stats/orderCount").asInt()).isEqualTo(1);
        assertThat(admin.read(path).at("/orderNos/0").asString()).isEqualTo("DD3793");
        // 隔离历史异常样本：申请成立后账款缺失，仍有成功支付也不能登记原件。
        jdbc.update("UPDATE finance_receivable SET deleted=1 WHERE id=3795");
        try {
            assertThat(admin.read(path).path("actions").toString()).doesNotContain("invoicePending.issue");
            assertThat(admin.read(BASE + "?status=PENDING&keyword=" + no).at("/items/0/actions").toString())
                    .doesNotContain("invoicePending.issue");
            var denial = upload(token, path + "/issue", 1, "NO-AR", LocalDate.now(BEIJING), 409);
            assertThat(denial).contains("微信支付结果尚未确认");
            assertThat(admin.read(path).path("status").asString()).isEqualTo("PENDING");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_invoice_document WHERE request_no=?",
                    Integer.class, no)).isZero();
            org.mockito.Mockito.verify(storage, org.mockito.Mockito.never()).upload(anyString(), anyString(), anyString(), anyLong(), any());
        } finally {
            jdbc.update("UPDATE finance_receivable SET deleted=0 WHERE id=3795");
        }
        assertThat(admin.read(path).path("actions").toString()).contains("invoicePending.issue");
        assertThat(admin.read(BASE + "?status=PENDING&keyword=" + no).at("/items/0/actions").toString())
                .contains("invoicePending.issue");
        var edit = Map.of("version", 1, "title", "球台门店", "invoiceType", "VAT_NORMAL", "taxRate", "13%");
        send(token, path, "PUT", edit, 200);
        send(token, path, "PUT", edit, 409);
        when(storage.upload(anyString(), anyString(), anyString(), anyLong(), any()))
                .thenAnswer(call -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    return "local/invoice/" + UUID.randomUUID() + ".png";
                });
        when(storage.sign(anyString())).thenAnswer(call -> "https://test.invalid/" + UUID.randomUUID());
        // 绕过原件选择器直传时也必须先检查 PDF，无效文件不得写入私桶。
        for (var invalid : List.of("%PDF-1.7\ntruncated", "%PDF-3.0\n%%EOF", "%PDF-2.0\n%%EOF\nother")) {
            assertThat(pdf(token, path + "/issue", 2, invalid, 400)).contains("PDF 内容不完整");
        }
        // 通过格式验证的样本仍须校验申请版本。
        pdf(token, path + "/issue", 1, "%PDF-1.7\n" + " ".repeat(4096) + "%%EOF\r\n", 409);
        // 单笔挂错同金额订单也必须拦截；经办财务与申请会员本就不同。
        jdbc.update("UPDATE finance_invoice_request SET user_no='OTHER' WHERE request_no=?", no);
        assertThat(upload(token, path + "/issue", 2, null, null, 409)).contains("申请人或俱乐部");
        jdbc.update("UPDATE finance_invoice_request SET user_no='INV-USER',club_code='OTHER' WHERE request_no=?", no);
        assertThat(upload(token, path + "/issue", 2, null, null, 409)).contains("申请人或俱乐部");
        jdbc.update("UPDATE finance_invoice_request SET club_code=NULL WHERE request_no=?", no);
        jdbc.update("UPDATE finance_payment_txn SET status='RECONCILE_NEEDED' WHERE id=3798");
        assertThat(upload(token, path + "/issue", 2, null, null, 409)).contains("微信到账");
        org.mockito.Mockito.verify(storage, org.mockito.Mockito.never()).upload(anyString(), anyString(), anyString(), anyLong(), any());
        jdbc.update("UPDATE finance_payment_txn SET status='SUCCEEDED' WHERE id=3798");
        upload(token, path + "/issue", 2);
        assertThat(admin.read(BASE + "?status=PENDING").get("total").asInt()).isZero();
        var issued = admin.read(BASE + "?status=ISSUED").at("/items/0");
        assertThat(issued.get("hasFile").asBoolean()).isTrue();
        assertBlankFace(issued);
        assertBlankFace(admin.read(path));
        assertBlankFace(admin.read(path).at("/files/0"));
        String uploader = staff.access("developer").name();
        assertThat(admin.read(path).at("/files/0/uploadedByName").asString()).isEqualTo(uploader).isNotBlank();
        assertThat(issued.path("files").isEmpty()).isTrue();
        assertThat(queries.detail(without("invoiceDone.preview"), no).files()).isEmpty();
        assertThat(admin.read(path).at("/files/0/url").asString()).isNotEqualTo(admin.read(path).at("/files/0/url").asString());
        String salesKey = jdbc.queryForObject("SELECT invoice_no FROM finance_invoice_document WHERE request_no=?", String.class, no);
        assertThat(salesKey).startsWith("FP");
        verifyInvalidIssuedLinks(admin, token, no);
        LocalDate date = LocalDate.now(BEIJING).minusDays(1);
        upload(token, path + "/file", 3, SALES_NUMBER + "0", date, 400);
        upload(token, path + "/file", 3, SALES_NUMBER, date.plusDays(2), 400);
        upload(token, path + "/file", 3, SALES_NUMBER, date, 200);
        assertFace(admin.read(path), SALES_NUMBER, date);
        assertThat(admin.read(BASE + "?status=ISSUED&keyword=" + SALES_NUMBER)
                .at("/items/0/requestNo").asString()).isEqualTo(no);
        var history = admin.read(path).get("files");
        assertThat(history.size()).isEqualTo(2);
        assertThat(history.at("/0/uploadedByName").asString()).isEqualTo(uploader);
        assertThat(history.at("/1/uploadedByName").asString()).isEqualTo(uploader);
        assertThat(history.get(0).get("current").asBoolean()).isTrue();
        assertThat(history.get(1).get("current").asBoolean()).isFalse();
        assertFace(history.get(0), SALES_NUMBER, date);
        assertBlankFace(history.get(1));
        send(token, path + "?version=4", "DELETE", null, 409);
        verifyExportDictionaries(admin, no);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_invoice_document_order WHERE order_no='DD3793'",
                Integer.class)).isOne();
        jdbc.update("INSERT INTO supply_supplier(id,supplier_code,name,tax_rate,invoice_type) VALUES (3791,'SUP-INV','专业台球器材','13%','LOCAL')");
        jdbc.update("INSERT INTO finance_supplier_payable(id,payable_no,supplier_code,payable_amount) VALUES (3792,'AP3792','SUP-INV',180)");
        // 账款尚无发票记录，不得在待开票或已开票台账中出现，也不能用应付号绕过入口校验。
        assertThat(admin.get(BASE + "/AP3792").statusCode()).isEqualTo(404);
        assertThat(admin.read("finance/payables/AP3792").at("/account/invoiceStatus").asString()).isEqualTo("NOT_APPLIED");
        upload(token, BASE + "/AP3792/issue", 1, null, null, 409);
        upload(token, BASE + "/supplier/AP3792", 1, null, null, 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_supplier_invoice WHERE payable_no='AP3792'",
                Integer.class)).isZero();
        jdbc.update("""
                INSERT INTO sys_dict_item(id,dict_type_id,dict_code,item_code,item_label)
                SELECT 379901,id,dict_code,'LOCAL','增值税普通发票' FROM sys_dict_type WHERE dict_code='invoice_type'
                """);
        verifySupplierReplacements(admin, token, date, salesKey);
        verifySalesReplacements(admin, token, path, date, salesKey);
        verifyPayableInvoiceFilter(admin);
        verifyPendingSupplierQuery(admin, token);
        verifyTabCounts(admin);
        verifySupplierInvoiceViews(admin, token, date);
        verifyRedExclusion(admin, no, salesKey);
        verifyInvalidPendingLinks(admin, token, 0);
        verifyOrderKeyword(admin);
        verifyInvalidPendingLinks(admin, token, 2);
        verifyLegacyCancellation(admin, token);
        verifyNetIssueAndReplay(admin, token);
        verifyExportSnapshot(admin);
        verifyPendingSupplierIssue(admin, token);
        verifySupplierTerms(admin, token);
    }

    private StaffPlatform.Actor without(String... excluded) {
        var current = staff.access("developer");
        var permissions = new java.util.HashMap<>(current.permissions());
        for (var code : excluded) permissions.remove(code);
        return new StaffPlatform.Actor(new StaffPlatform.Access(current.id(), current.username(), current.name(),
                current.epoch(), false, current.roles(), current.units(), current.enabledWarehouseUnits(), permissions), "127.0.0.1");
    }

    private void verifyPendingSupplierQuery(Browser admin, String token) throws Exception {
        String filter = "?status=PENDING&businessType=SUPPLIER_PAYABLE&keyword=ap3795&invoiceType=VAT_NORMAL";
        var page = admin.read(BASE + filter + "&size=1&page=2");
        assertThat(page.path("total").asInt()).isEqualTo(2);
        assertThat(page.at("/stats/supplierCount").asInt()).isEqualTo(2);
        assertThat(page.at("/stats/totalAmount").asInt()).isEqualTo(115 + 155);
        assertThat(page.at("/stats/taxRates/0/count").asInt()).isEqualTo(2);
        var bill = admin.read(BASE + "/AP37951");
        assertThat(page.at("/items/0")).isEqualTo(bill);
        assertThat(bill.path("createdAt").isNull()).isTrue();
        assertThat(bill.path("requestNo").asString()).isEqualTo("AP37951");
        assertThat(bill.path("payableNo").asString()).isEqualTo("AP37951");
        assertThat(bill.path("title").asString()).isEqualTo("专业台球器材");
        assertThat(bill.path("totalAmount").asInt()).isEqualTo(115);
        assertThat(bill.path("taxRate").asString()).isEqualTo("13%");
        assertThat(bill.path("actions").size()).isOne();
        assertThat(bill.at("/actions/0").asString()).isEqualTo("invoicePending.issue");
        assertThat(invoices.find("AP37951")).isNull();
        var issuer = without("payables", "payables.invoice");
        var pending = queries.page(issuer, InvoiceStatus.PENDING, "AP37951", "SUPPLIER_PAYABLE", null, 1, 10);
        assertThat(pending.items()).singleElement().isEqualTo(queries.detail(issuer, "AP37951"));
        assertThat(pending.items().getFirst().actions()).containsExactly("invoicePending.issue");
        assertThat(queries.detail(issuer, "AP37952").actions()).isEmpty();
        assertThat(queries.detail(without("invoicePending.issue"), "AP37951").actions()).isEmpty();
        for (String missing : List.of("invoicePending", "invoicePending.issue")) {
            var actor = without(missing);
            assertThatThrownBy(() -> commands.issue(actor, "AP37951", "unauth", null, 1, null, null))
                    .isInstanceOf(BizException.class).hasMessageContaining("财务操作权限");
        }
        for (String missing : List.of("payables", "payables.invoice")) {
            var actor = without(missing);
            assertThatThrownBy(() -> commands.supplier(actor, "AP37951", "unauth", null, 1, null, null))
                    .isInstanceOf(BizException.class).hasMessageContaining("财务操作权限");
        }
        assertThatThrownBy(() -> queries.detail(without("invoicePending"), "AP37951")).isInstanceOf(BizException.class);
        assertThat(admin.read(BASE + "/AP37952").path("actions").isEmpty()).isTrue();
        upload(token, BASE + "/AP37952/issue", 2, null, null, 409);
        upload(token, BASE + "/AP37951/file", 2, null, null, 409);
        assertThat(admin.read(BASE + filter.replace("VAT_NORMAL", "VAT_SPECIAL")).path("total").asInt()).isZero();
        String title = java.net.URLEncoder.encode("台球", java.nio.charset.StandardCharsets.UTF_8);
        assertThat(admin.read(BASE + filter.replace("ap3795", title)).path("total").asInt()).isEqualTo(2);
        var export = admin.download(BASE + "/export" + filter);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(export.body()))) {
            var sheet = book.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(2);
            var row = sheet.getRow(2);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("-");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("AP37951");
            assertThat(row.getCell(6).getNumericCellValue() + sheet.getRow(1).getCell(6).getNumericCellValue()).isEqualTo(270);
            assertThat(row.getCell(8).getNumericCellValue()).isEqualTo(0.13);
            assertThat(row.getCell(10).getStringCellValue()).isEqualTo("待开票");
        }
    }

    private void verifyPendingSupplierIssue(Browser admin, String token) throws Exception {
        var path = BASE + "/AP37951";
        String key = UUID.randomUUID().toString();
        String data = "%PDF-1.7\n" + " ".repeat(4096) + "%%EOF\r\n";
        pdf(token, BASE + "/supplier/AP37951", 1, data, 400);
        var file = new MockMultipartFile("file", "invoice.pdf", "application/pdf",
                data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var issuer = without("payables", "payables.invoice");
        var first = commands.issue(issuer, "AP37951", key, file, 2, null, null);
        assertThat(first.requestNo()).isEqualTo("AP37951");
        assertThat(commands.issue(issuer, "AP37951", key, file, 2, null, null)).isEqualTo(first);
        for (String missing : List.of("invoicePending", "invoicePending.issue")) {
            var actor = without(missing);
            assertThatThrownBy(() -> commands.issue(actor, "AP37951", key, file, 2, null, null))
                    .isInstanceOf(BizException.class).hasMessageContaining("财务操作权限");
        }
        var replay = pdf(token, path + "/issue", 2, data, 200, key);
        assertThat(pdf(token, path + "/issue", 2, data, 200, key)).isEqualTo(replay);
        pdf(token, path + "/issue", 2, data, 409);
        pdf(token, path + "/issue", 3, data, 409);
        var issued = admin.read(path);
        assertThat(issued.path("status").asString()).isEqualTo("ISSUED");
        assertThat(issued.path("totalAmount").asInt()).isEqualTo(115);
        assertThat(issued.path("files").size()).isOne();
        assertThat(issued.path("version").asInt()).isEqualTo(3);
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx -> ledgers.markInvoicePending(
                "AP37951", "SUP-INV", 3, staff.access("developer").id()))).isInstanceOf(BizException.class);
        assertThat(admin.read(BASE + "?status=PENDING&keyword=AP37951").path("total").asInt()).isZero();
        assertThat(admin.read("finance/payables/AP37951").at("/account/invoiceStatus").asString()).isEqualTo("ISSUED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_supplier_invoice WHERE payable_no='AP37951'",
                Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_invoice_request WHERE request_no='AP37951'",
                Integer.class)).isZero();
    }

    /** 模拟已授权的采购确认事件。应付、导出和进项登记不得随后续供应商档案修改而漂移。 */
    private void verifySupplierTerms(Browser admin, String token) throws Exception {
        jdbc.update("""
                INSERT INTO finance_supplier_payable(id,payable_no,supplier_code,purchase_receipt_no,payable_amount)
                VALUES (37953,'AP37953','SUP-INV','PR37953',280)
                """);
        var terms = new PayableTerms("AP37953", "PR37953", "SUP-INV", "月结 30 天", "13%", "LOCAL");
        var event = new PayableTerms.Confirmed(terms, 3791);
        var mismatched = new PayableTerms("AP37953", "PR37954", "SUP-INV", "月结 30 天", "13%", "LOCAL");
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx ->
                events.publishEvent(new PayableTerms.Confirmed(mismatched, 3791)))).isInstanceOf(BizException.class);
        transactions.executeWithoutResult(tx -> {
            events.publishEvent(event);
            tx.setRollbackOnly();
        });
        String account = "finance/payables/AP37953";
        assertThat(admin.read(account).at("/account/version").asInt()).isOne();
        transactions.executeWithoutResult(tx -> events.publishEvent(event));
        transactions.executeWithoutResult(tx -> events.publishEvent(event));
        var conflict = new PayableTerms("AP37953", "PR37953", "SUP-INV", "现结", "9%", "LOCAL");
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx ->
                events.publishEvent(new PayableTerms.Confirmed(conflict, 3791)))).isInstanceOf(BizException.class);
        jdbc.update("UPDATE supply_supplier SET settlement_mode='现结',tax_rate='9%',invoice_type='OTHER' WHERE supplier_code='SUP-INV'");
        var bill = admin.read(account).get("account");
        assertThat(bill.path("version").asInt()).isEqualTo(2);
        assertThat(bill.path("settlementMode").asString()).isEqualTo("月结 30 天");
        assertThat(bill.path("taxRate").asString()).isEqualTo("13%");
        assertThat(bill.path("invoiceType").asString()).isEqualTo("LOCAL");
        var filter = "?keyword=AP37953&settlementMode=" + java.net.URLEncoder.encode("月结 30 天", java.nio.charset.StandardCharsets.UTF_8);
        assertThat(admin.read("finance/payables" + filter).path("total").asInt()).isOne();
        var export = admin.download("finance/payables/export" + filter);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(export.body()))) {
            var row = book.getSheetAt(0).getRow(1);
            assertThat(row.getCell(6).getStringCellValue()).isEqualTo("月结 30 天");
            assertThat(row.getCell(8).getNumericCellValue()).isEqualTo(0.13);
        }
        assertThat(bill.path("invoiceStatus").asString()).isEqualTo("NOT_APPLIED");
        assertThat(bill.path("invoiceRequestNo").isNull() || bill.path("invoiceRequestNo").isMissingNode()).isTrue();
        assertThat(admin.get(BASE + "/AP37953").statusCode()).isEqualTo(404);
        for (String state : List.of("PENDING", "ISSUED")) {
            var none = admin.read(BASE + "?keyword=AP37953&status=" + state);
            assertThat(none.path("total").asLong()).isZero();
            assertThat(none.at("/stats/supplierCount").asLong()).isZero();
        }
        upload(token, BASE + "/AP37953/issue", 2, null, null, 409);
        upload(token, BASE + "/supplier/AP37953", 2);
        var ticket = admin.read(BASE + "/AP37953");
        assertThat(ticket.get("invoiceType").asString()).isEqualTo("VAT_NORMAL");
        assertThat(ticket.get("taxRate").asString()).isEqualTo("13%");
        transactions.executeWithoutResult(tx -> events.publishEvent(event));
        assertThat(admin.read(account).at("/account/version").asInt()).isEqualTo(3);
    }

    private void assertInvoiceBalance(String held, String refunded) {
        var head = tradeReads.find("DD3793");
        var occupied = invoices.reserved(List.of(head.orderNo()), null);
        if (held == null) assertThat(occupied).isEmpty();
        else assertThat(occupied).singleElement().satisfies(r -> {
            assertThat(r.allocationValid()).isTrue();
            assertThat(r.amount()).isEqualByComparingTo(held);
        });
        assertThat(eligibility.blocksRefund(head)).isEqualTo(held != null);
        assertThat(eligibility.applicableOrders(List.of(head))).isEmpty();
        assertThat(jdbc.queryForObject("SELECT SUM(refund_amount) FROM finance_refund_txn WHERE order_no='DD3793' AND status='SUCCEEDED'",
                BigDecimal.class)).isEqualByComparingTo(refunded);
    }

    /** 撤销释放占用，恢复只接受当前撤销版本和已确认净额。旧重开与恢复请求均不得跨轮生效。 */
    private int verifyCancelledReopen(Browser admin, String token, String path, String next) throws Exception {
        String target = BASE + "/" + next;
        String search = BASE + "/reversals?keyword=" + next;
        String previous = null;
        for (int i = 0; i < 2; i++) {
            int version = admin.read(target).get("version").asInt();
            send(token, target + "?version=" + version, "DELETE", null, 200);
            assertInvoiceBalance(null, "61.01");
            assertThat(invoices.reversedOrders(List.of("DD3793"))).containsExactly("DD3793");
            assertThatThrownBy(() -> apply("cancelled-reopen")).isInstanceOf(BizException.class);
            assertThat(admin.write("POST", path, null, 200).get("requestNo").asString()).isEqualTo(next);
            var row = admin.read(search).get(0);
            assertThat(row.get("reopenedStatus").asString()).isEqualTo("CANCELLED");
            assertThat(row.get("reopenedVersion").asInt()).isEqualTo(version + 1);
            assertThat(row.get("reopenAmount").decimalValue()).isEqualByComparingTo("118.99");
            String restore = path + "?restoreRequestNo=" + next + "&restoreVersion=" + (version + 1);
            if (previous != null) admin.write("POST", previous, null, 409);
            admin.write("POST", restore, null, 409);
            admin.write("POST", restore + "&restoreAmount=119.99", null, 409);
            previous = restore + "&restoreAmount=118.99";
            for (int click = 0; click < 2; click++) {
                assertThat(admin.write("POST", previous, null, 200).get("requestNo").asString()).isEqualTo(next);
            }
            assertThat(admin.read(target).get("version").asInt()).isEqualTo(version + 2);
            assertThat(invoices.allocations(List.of(next))).hasSize(1);
            assertThat(invoices.reversedOrders(List.of("DD3793"))).isEmpty();
            assertInvoiceBalance("118.99", "61.01");
        }
        return admin.read(target).get("version").asInt();
    }

    /** 红冲后按净额重开。模拟原件传输期间原单发生新的退款，提交必须重新核验。 */
    private void verifyNetIssueAndReplay(Browser admin, String token) throws Exception {
        // 这里验证上传期间的金额变动，使用已到账的历史回执，避免把容器时钟回拨误测成未来回执。
        jdbc.update("""
                INSERT INTO finance_refund_txn(id,refund_no,payment_txn_no,order_no,channel,refund_amount,status,
                    refunded_at,channel_refund_no)
                VALUES (37991,'TK37991','ZF3798','DD3793','WECHAT',60.01,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 10 SECOND,'WX-REFUND-37991')
                """);
        String no = apply("net-invoice");
        String path = BASE + "/" + no;
        assertThat(admin.read(path).get("totalAmount").asDouble()).isEqualTo(119.99);
        org.mockito.Mockito.clearInvocations(storage);
        org.mockito.Mockito.doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            jdbc.update("UPDATE finance_refund_txn SET refund_amount=61 WHERE id=37991");
            return "local/invoice/aborted.png";
        }).doReturn("local/invoice/net.png").when(storage)
                .upload(anyString(), anyString(), anyString(), anyLong(), any());
        String key = UUID.randomUUID().toString();
        assertThat(upload(token, path + "/issue", 1, "NET3793", LocalDate.now(BEIJING), 409, key)).contains("可开余额已变动");
        org.mockito.Mockito.verify(storage).discard("local/invoice/aborted.png");
        assertThat(admin.read(path).get("status").asString()).isEqualTo("PENDING");
        jdbc.update("UPDATE finance_refund_txn SET refund_amount=60.01 WHERE id=37991");
        String result = upload(token, path + "/issue", 1, "NET3793", LocalDate.now(BEIJING), 200, key);
        assertThat(upload(token, path + "/issue", 1, "NET3793", LocalDate.now(BEIJING), 200, key)).isEqualTo(result);
        org.mockito.Mockito.verify(storage, org.mockito.Mockito.times(2))
                .upload(anyString(), anyString(), anyString(), anyLong(), any());
        org.mockito.Mockito.verify(storage, org.mockito.Mockito.never()).discard("local/invoice/net.png");
        assertThat(jdbc.queryForObject("SELECT amount FROM finance_invoice_document WHERE request_no=?",
                java.math.BigDecimal.class, no)).isEqualByComparingTo("119.99");
        // 旧申请显示已开但蓝票与订单的分摊缺档。不可按未占用处理，也不创建第四个主状态。
        var actor = without();
        var row = invoices.find(no);
        try {
            jdbc.update("UPDATE finance_invoice_document_order SET deleted=1 WHERE invoice_no=?", row.invoiceNo());
            var disputed = admin.read("trade/orders/DD3793").path("invoice");
            assertThat(disputed.path("status").asString()).isIn("NOT_APPLIED", "PENDING", "ISSUED");
            assertThat(disputed.path("blockedReason").asString()).contains("发票分摊与申请不一致");
            assertThat(eligibility.blocksRefund(tradeReads.find("DD3793"))).isTrue();
            assertThat(eligibility.applicableOrders(List.of(tradeReads.find("DD3793")))).isEmpty();
        } finally {
            jdbc.update("UPDATE finance_invoice_document_order SET deleted=0 WHERE invoice_no=?", row.invoiceNo());
        }
        assertInvoiceBalance("119.99", "60.01");
        var first = new com.rigour.mall.finance.api.invoice.InvoiceReversals.Receipt("TEST-PART-1", no, "DD3793",
                row.invoiceNo(), row.printedNo(), row.version(), new BigDecimal("19.99"), LocalDate.now(BEIJING));
        String redKey = UUID.randomUUID().toString();
        String redPath = path + "/reversals";
        var registered = upload(token, redPath, (int) row.version(), "TEST-PART-1", first.issuedOn(), 200, redKey);
        assertThat(upload(token, redPath, (int) row.version(), "TEST-PART-1", first.issuedOn(), 200, redKey)).isEqualTo(registered);
        var firstHistory = admin.read(BASE + "/reversals?keyword=" + no);
        assertInvoiceBalance("119.99", "60.01");
        String partialPath = BASE + "/reversals/" + firstHistory.at("/0/redNo").asString();
        admin.write("POST", partialPath + "/reopen", null, 409);
        assertThat(firstHistory.at("/0/hasFile").asBoolean()).isTrue();
        assertThat(firstHistory.at("/0/credited").asDouble()).isEqualTo(19.99);
        assertThat(admin.read(path).path("actions").toString()).doesNotContain("invoiceDone.replace");
        assertThatThrownBy(() -> redReceipts.reopen(actor, first)).isInstanceOf(BizException.class);
        assertThat(admin.read(path).get("status").asString()).isEqualTo("ISSUED");
        assertThatThrownBy(() -> apply("partial-credit")).isInstanceOf(BizException.class);
        var last = new com.rigour.mall.finance.api.invoice.InvoiceReversals.Receipt("TEST-PART-2", no, "DD3793",
                row.invoiceNo(), row.printedNo(), invoices.find(no).version(), new BigDecimal("100.00"), LocalDate.now(BEIJING));
        redReceipts.accept(actor, last);
        assertInvoiceBalance(null, "60.01");
        var history = admin.read(BASE + "/reversals?keyword=" + no);
        assertThat(history.at("/0/reopenAmount").decimalValue()).isEqualByComparingTo("119.99");
        assertThat(history.at("/0/creditedThroughReceipt").decimalValue()).isEqualByComparingTo("119.99");
        assertThat(history.at("/1/creditedThroughReceipt").decimalValue()).isEqualByComparingTo("19.99");
        var firstOnly = admin.read(BASE + "/reversals?keyword=TEST-PART-1");
        assertThat(firstOnly.at("/0/creditedThroughReceipt").decimalValue()).isEqualByComparingTo("19.99");
        assertThat(firstOnly.at("/0/credited").decimalValue()).isEqualByComparingTo("119.99");
        assertThat(admin.get(path).statusCode()).isEqualTo(404);
        assertThatThrownBy(() -> redReceipts.reopen(actor, first)).isInstanceOf(BizException.class);
        assertThat(invoices.reversedOrders(List.of("DD3793"))).containsExactly("DD3793");
        assertThatThrownBy(() -> apply("after-full-red")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> redReceipts.reopen(without("invoiceDone.reopen"), last)).isInstanceOf(BizException.class);
        jdbc.update("UPDATE finance_refund_txn SET refund_amount=180.00 WHERE id=37991");
        assertInvoiceBalance(null, "180.00");
        var zero = admin.read(BASE + "/reversals?keyword=" + no);
        assertThat(zero.at("/0/noReissueNeeded").asBoolean()).isTrue();
        assertThat(zero.at("/0/reopenAmount").isNull() || zero.at("/0/reopenAmount").isMissingNode()).isTrue();
        admin.write("POST", BASE + "/reversals/" + zero.at("/0/redNo").asString() + "/reopen", null, 409);
        jdbc.update("UPDATE finance_refund_txn SET refund_amount=61.01 WHERE id=37991");
        var lastHistory = admin.read(BASE + "/reversals?keyword=" + no);
        assertThat(lastHistory.at("/0/reopenAmount").asDouble()).isEqualTo(118.99);
        String reopenPath = BASE + "/reversals/" + lastHistory.at("/0/redNo").asString() + "/reopen";
        String next = admin.write("POST", reopenPath, null, 200).get("requestNo").asString();
        assertThat(redReceipts.reopen(actor, last)).isEqualTo(next);
        assertThat(next).isNotEqualTo(no);
        assertThat(invoices.reversedOrders(List.of("DD3793"))).isEmpty();
        assertThat(admin.read(BASE + "/reversals?keyword=" + no).at("/0/reopenedStatus").asString()).isEqualTo("PENDING");
        assertInvoiceBalance("118.99", "61.01");
        var pending = admin.read(BASE + "/" + next);
        assertThat(pending.get("totalAmount").asDouble()).isEqualTo(118.99);
        assertThat(pending.get("status").asString()).isEqualTo("PENDING");
        assertThat(pending.at("/orderNos/0").asString()).isEqualTo("DD3793");
        int restoredVersion = verifyCancelledReopen(admin, token, reopenPath, next);
        upload(token, BASE + "/" + next + "/issue", restoredVersion, "REISSUE3793", LocalDate.now(BEIJING), 200);
        assertInvoiceBalance("118.99", "61.01");
        assertThat(invoices.files(row.invoiceNo())).hasSize(1);
        upload(token, path + "/issue", (int) row.version() + 2, "OLD3793", last.issuedOn(), 409);
        upload(token, BASE + "/" + next + "/issue", restoredVersion + 1, "DUP3793", last.issuedOn(), 409);
        assertThat(admin.read(BASE + "/reversals?keyword=" + no).at("/0/reopenedRequestNo").asString()).isEqualTo(next);
        assertThat(admin.read(BASE + "/reversals?keyword=" + no).at("/0/reopenedStatus").asString()).isEqualTo("ISSUED");
        assertThat(admin.write("POST", reopenPath, null, 200).get("requestNo").asString()).isEqualTo(next);
        assertThat(admin.read(BASE + "?status=PENDING&keyword=DD3793").get("total").asInt()).isZero();
        assertThat(admin.read(BASE + "?status=ISSUED&keyword=DD3793").get("total").asInt()).isEqualTo(1);
        assertThatThrownBy(() -> apply("after-reopen")).isInstanceOf(BizException.class);
        assertThat(redReceipts.reopen(actor, last)).isEqualTo(next);
        assertThat(admin.read(BASE + "/" + next).get("status").asString()).isEqualTo("ISSUED");
    }

    /** 第一批读取后由另一连接撤销首笔，目标快照仍有 501 个唯一申请，下一次导出才减少到 500。 */
    private void verifyExportSnapshot(Browser admin) throws Exception {
        jdbc.update("""
                INSERT INTO finance_invoice_request(id,request_no,user_no,invoice_type,title,total_amount,status)
                WITH RECURSIVE seq(n) AS (SELECT 380001 UNION ALL SELECT n + 1 FROM seq WHERE n < 380501)
                SELECT n,CONCAT('KP',n),'INV-USER','VAT_NORMAL','快照样本',1,'PENDING' FROM seq
                """);
        var actor = new StaffPlatform.Actor(staff.access("developer"), "127.0.0.1");
        var query = queries.exportQuery(actor, InvoiceStatus.PENDING, "KP380", "MERCHANT_ORDER", null);
        var numbers = new ArrayList<String>();
        long count = queries.exportRows(actor, query, row -> {
            numbers.add(row.requestNo());
            if (numbers.size() == 500) {
                CompletableFuture.runAsync(() -> jdbc.update("""
                        UPDATE finance_invoice_request SET deleted=1 WHERE request_no=?
                        """, numbers.getFirst())).orTimeout(10, TimeUnit.SECONDS).join();
            }
        });
        assertThat(count).isEqualTo(501);
        assertThat(numbers).hasSize(501).doesNotHaveDuplicates().contains("KP380001", "KP380501");
        var download = admin.download(BASE + "/export?status=PENDING&keyword=KP380");
        assertThat(download.statusCode()).isEqualTo(200);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(download.body()))) {
            var sheet = book.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(500);
            for (int row = 1; row <= 500; row++) {
                assertThat(sheet.getRow(row).getCell(0).getStringCellValue()).isEqualTo(numbers.get(row));
            }
        }
    }

    /** 明确待开票按应付单筛选，不能据此生成商户开票申请。 */
    private void verifyPayableInvoiceFilter(Browser admin) throws Exception {
        String list = "finance/payables";
        jdbc.update("""
                INSERT INTO finance_supplier_payable(id,payable_no,supplier_code,payable_amount,status)
                VALUES (37951,'AP37951','SUP-INV',115,'OPEN'),(37952,'AP37952','SUP-INV',155,'OPEN')
                """);
        var actor = staff.access("developer").id();
        assertThat(admin.read(list).at("/summary/pendingInvoiceCount").asLong()).isZero();
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx ->
                ledgers.markInvoicePending("AP37951", "SUP-OTHER", 1, actor))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx ->
                ledgers.markInvoicePending("AP37951", "SUP-INV", 2, actor))).isInstanceOf(BizException.class);
        transactions.executeWithoutResult(tx -> {
            ledgers.markInvoicePending("AP37951", "SUP-INV", 1, actor);
            tx.setRollbackOnly();
        });
        assertThat(admin.read(list).at("/summary/pendingInvoiceCount").asLong()).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT invoice_pending_at IS NULL FROM finance_supplier_payable WHERE payable_no='AP37951'",
                Boolean.class)).isTrue();
        for (String no : List.of("AP37951", "AP37952", "AP37951")) {
            transactions.executeWithoutResult(tx -> ledgers.markInvoicePending(no, "SUP-INV", 1, actor));
        }
        assertThat(admin.read(list + "/AP37951").at("/account/version").asLong()).isEqualTo(2);
        jdbc.update("UPDATE finance_supplier_payable SET status='CLOSED' WHERE payable_no='AP37952'");
        assertThat(admin.read(list).at("/summary/pendingInvoiceCount").asLong()).isEqualTo(2);
        var pending = admin.read(list + "?invoiceStatus=PENDING&size=1&page=2");
        assertThat(pending.path("total").asLong()).isEqualTo(2);
        assertThat(pending.at("/items/0/payableNo").asString()).isEqualTo("AP37951");
        assertThat(pending.at("/summary/totalAmount").asInt()).isEqualTo(270);
        assertThat(pending.at("/summary/unpaidAmount").asInt()).isEqualTo(115);
        assertThat(pending.at("/summary/pendingInvoiceCount").asLong()).isEqualTo(2);
        var issued = admin.read(list + "?invoiceStatus=ISSUED");
        assertThat(issued.path("total").asLong()).isOne();
        assertThat(issued.at("/items/0/payableNo").asString()).isEqualTo("AP3792");
        assertThat(issued.at("/summary/pendingInvoiceCount").asLong()).isZero();
        assertThat(issued.at("/summary/totalAmount").asInt()).isEqualTo(180);
        // 进项票条件限制全部统计，当前付款状态只限制卡片和列表，其他付款状态仍保留笔数。
        var open = admin.read(list + "?invoiceStatus=PENDING&status=OPEN");
        assertThat(open.path("total").asLong()).isOne();
        assertThat(open.at("/items/0/payableNo").asString()).isEqualTo("AP37951");
        assertThat(open.at("/summary/totalAmount").asInt()).isEqualTo(115);
        assertThat(open.at("/summary/pendingInvoiceCount").asLong()).isOne();
        assertThat(open.at("/summary/openCount").asLong()).isOne();
        assertThat(open.at("/summary/closedCount").asLong()).isOne();
        var registered = admin.read(list + "?invoiceStatus=ISSUED&status=OPEN");
        assertThat(registered.path("total").asLong()).isOne();
        assertThat(registered.at("/items/0/payableNo").asString()).isEqualTo("AP3792");
        var closed = admin.read(list + "?invoiceStatus=PENDING&status=CLOSED");
        assertThat(closed.path("total").asLong()).isOne();
        assertThat(closed.at("/items/0/payableNo").asString()).isEqualTo("AP37952");
        assertThat(closed.at("/summary/totalAmount").asInt()).isEqualTo(155);
        assertThat(closed.at("/summary/unpaidAmount").asInt()).isZero();
        assertThat(closed.at("/summary/pendingInvoiceCount").asLong()).isOne();
        var empty = admin.read(list + "?invoiceStatus=ISSUED&status=CLOSED");
        assertThat(empty.path("total").asLong()).isZero();
        assertThat(empty.path("items").isEmpty()).isTrue();
        assertThat(empty.at("/summary/totalAmount").asInt()).isZero();
        assertThat(empty.at("/summary/pendingInvoiceCount").asLong()).isZero();
        assertThat(empty.at("/summary/openCount").asLong()).isOne();
        assertThat(empty.at("/summary/closedCount").asLong()).isZero();
        String query = "?invoiceStatus=PENDING&status=CLOSED&keyword=AP3795";
        var filtered = admin.read(list + query);
        assertThat(filtered.path("total").asLong()).isOne();
        assertThat(filtered.path("items")).isEqualTo(closed.path("items"));
        assertThat(filtered.path("summary")).isEqualTo(closed.path("summary"));
        assertThat(admin.read(list + "?invoiceStatus=PENDING&status=OPEN&keyword=AP379").path("summary"))
                .isEqualTo(open.path("summary"));
        var download = admin.download(list + "/export" + query);
        assertThat(download.statusCode()).isEqualTo(200);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(download.body()))) {
            assertThat(book.getSheetAt(0).getLastRowNum()).isOne();
            assertThat(book.getSheetAt(0).getRow(1).getCell(0).getStringCellValue()).isEqualTo("AP37952");
        }
        var invalid = admin.write("GET", list + "?invoiceStatus=NOT_APPLIED", null, 400);
        assertThat(invalid.at("/errors/0/field").asString()).isEqualTo("invoiceStatus");
    }

    /** 只替换历史关联读取结果，沿用已开票原件。换件被拒时不得上传或改变票据版本。 */
    private void verifyInvalidIssuedLinks(Browser admin, String token, String no) throws Exception {
        var path = BASE + "/" + no;
        var version = admin.read(path).path("version").asInt();
        var legacy = List.of(new InvoiceAllocation(no, "DD3793", new BigDecimal("80.00")),
                new InvoiceAllocation(no, "DD3794", new BigDecimal("100.00")));
        org.mockito.Mockito.clearInvocations(storage);
        for (var links : List.of(List.<InvoiceAllocation>of(), legacy)) {
            org.mockito.Mockito.doReturn(links).when(invoices).allocations(List.of(no));
            try {
                var detail = admin.read(path);
                assertThat(detail.path("orderNos").size()).isEqualTo(links.size());
                assertThat(detail.path("actions").size()).isOne();
                assertThat(detail.at("/actions/0").asString()).isEqualTo("invoiceDone.preview");
                assertThat(detail.path("files").size()).isOne();
                assertInvalidLink(upload(token, path + "/file", version, null, null, 409));
                var unchanged = admin.read(path);
                assertThat(unchanged.path("version").asInt()).isEqualTo(version);
                assertThat(unchanged.path("files").size()).isOne();
                assertThat(unchanged.path("status").asString()).isEqualTo("ISSUED");
            } finally {
                org.mockito.Mockito.reset(invoices);
            }
        }
        org.mockito.Mockito.verify(storage, org.mockito.Mockito.never())
                .upload(anyString(), anyString(), anyString(), anyLong(), any());
    }

    /** 复用已有待补充历史样本，分别检查无关联、两笔关联，先拦截再上传。 */
    private void verifyInvalidPendingLinks(Browser admin, String token, int links) throws Exception {
        String path = BASE + "/KP37980";
        var prior = admin.read(path);
        var version = prior.path("version").asInt();
        assertThat(prior.path("orderNos").size()).isEqualTo(links);
        assertThat(prior.path("actions").size()).isOne();
        assertThat(prior.at("/actions/0").asString()).isEqualTo("invoicePending.delete");
        var edit = Map.of("version", version, "title", "不得改写的抬头", "invoiceType", "VAT_NORMAL");
        org.mockito.Mockito.clearInvocations(storage);
        assertInvalidLink(send(token, path, "PUT", edit, 409));
        assertInvalidLink(upload(token, path + "/issue", version, null, null, 409));
        org.mockito.Mockito.verify(storage, org.mockito.Mockito.never())
                .upload(anyString(), anyString(), anyString(), anyLong(), any());
        var after = admin.read(path);
        assertThat(after.path("title")).isEqualTo(prior.path("title"));
        assertThat(after.path("version").asInt()).isEqualTo(version);
        assertThat(after.path("orderNos")).isEqualTo(prior.path("orderNos"));
        assertThat(after.path("status").asString()).isEqualTo("PENDING");
        assertThat(after.path("hasFile").asBoolean()).isFalse();
    }

    private void assertInvalidLink(String response) {
        var problem = json.readTree(response);
        assertThat(problem.path("code").asString()).isEqualTo("STATE_CONFLICT");
        assertThat(problem.path("reason").asString()).isEqualTo("INVOICE_ORDER_LINK_INVALID");
        assertThat(problem.path("reasonCode").isString()).isTrue();
        assertThat(problem.path("reasonCode").asString()).isEqualTo("72000268");
        assertThat(problem.path("detail").asString()).isEqualTo("发票未关联唯一订单，请核对原申请");
    }

    private void verifyLegacyCancellation(Browser admin, String token) throws Exception {
        var path = BASE + "/KP37980";
        var orders = List.of("DD37981", "DD37982");
        var links = invoices.allocations(List.of("KP37980"));
        assertThat(links).extracting(InvoiceAllocation::orderNo).containsExactlyInAnyOrderElementsOf(orders);
        var held = invoices.reserved(orders, null);
        assertThat(held).extracting(row -> row.orderNo()).containsExactlyInAnyOrderElementsOf(orders);
        assertThat(held).allSatisfy(row -> assertThat(row.amount())
                .isEqualByComparingTo("DD37981".equals(row.orderNo()) ? "80.00" : "100.00"));
        var request = path + "?version=" + admin.read(path).path("version").asInt();
        var key = UUID.randomUUID().toString();
        String canceled = send(token, request, "DELETE", null, 200, key);
        assertThat(send(token, request, "DELETE", null, 200, key)).isEqualTo(canceled);
        assertThat(invoices.reserved(orders, null)).isEmpty();
        assertThat(invoices.allocations(List.of("KP37980"))).containsExactlyInAnyOrderElementsOf(links);
        assertThat(admin.read(BASE + "?status=PENDING&keyword=KP37980").path("total").asInt()).isZero();
    }

    /** 历史同一申请命中多笔订单，列表、金额、各业务页签和导出均只算一次。 */
    private void verifyOrderKeyword(Browser admin) throws Exception {
        jdbc.update("""
                INSERT INTO finance_invoice_order(id,request_no,order_no,applied_amount,deleted)
                VALUES (37981,'KP37980','DD37981',80,0),
                       (37982,'KP37980','DD37982',100,0),
                       (37983,'KP37980','DD37991',100,1)
                """);
        String query = "?status=PENDING&keyword=DD3798";
        verifyInvoiceKeywordScope(admin, "PENDING");
        var all = admin.read(BASE + query);
        assertThat(all.path("total").asLong()).isOne();
        assertThat(all.path("items").size()).isOne();
        assertThat(all.at("/items/0/requestNo").asString()).isEqualTo("KP37980");
        assertThat(all.at("/items/0/orderNos").size()).isEqualTo(2);
        assertThat(all.at("/stats/orderCount").asLong()).isOne();
        assertThat(all.at("/stats/supplierCount").asLong()).isZero();
        assertThat(all.at("/stats/totalAmount").asInt()).isEqualTo(180);
        assertThat(all.at("/stats/taxRates/0/count").asLong()).isOne();
        assertThat(all.at("/stats/taxRates/0/taxRate").asString()).isEqualTo("0%");
        assertThat(all.at("/items/0/taxRate").isNull()).isTrue();
        var orders = admin.read(BASE + query + "&businessType=MERCHANT_ORDER");
        assertThat(orders.path("items")).isEqualTo(all.path("items"));
        assertThat(orders.path("stats")).isEqualTo(all.path("stats"));
        var suppliers = admin.read(BASE + query + "&businessType=SUPPLIER_PAYABLE");
        assertThat(suppliers.path("total").asLong()).isZero();
        assertThat(suppliers.at("/stats/orderCount").asLong()).isOne();
        assertThat(suppliers.at("/stats/supplierCount").asLong()).isZero();
        assertThat(suppliers.at("/stats/totalAmount").asInt()).isZero();
        assertThat(admin.read(BASE + "?status=PENDING&keyword=DD37991").path("total").asLong()).isZero();
        var download = admin.download(BASE + "/export" + query);
        assertThat(download.statusCode()).isEqualTo(200);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(download.body()))) {
            assertThat(book.getSheetAt(0).getLastRowNum()).isOne();
            var sheet = book.getSheetAt(0);
            var row = sheet.getRow(1);
            assertInvoiceHeaders(sheet);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("KP37980");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("DD37981、DD37982");
            assertThat(row.getCell(3).getCellStyle().getWrapText()).isTrue();
            assertThat(sheet.getColumnWidth(3)).isGreaterThanOrEqualTo(44 * 256);
            assertThat(row.getCell(6).getNumericCellValue()).isEqualTo(180);
            assertThat(row.getCell(6).getCellStyle().getDataFormatString()).isEqualTo("#,##0.00");
            assertThat(row.getCell(8).getNumericCellValue()).isZero();
            assertThat(row.getCell(8).getCellStyle().getDataFormatString()).isEqualTo("0%");
            assertThat(row.getCell(9).getStringCellValue()).isEqualTo("-");
        }
    }

    /** 申请方编码不能把抬头、单号均不匹配的记录带入页签、汇总或导出。 */
    private void verifyInvoiceKeywordScope(Browser admin, String status) throws Exception {
        for (String code : List.of("INV-USER", "SUP-INV")) {
            var query = "?status=" + status + "&keyword=" + code;
            var empty = admin.read(BASE + query);
            assertThat(empty.path("total").asLong()).isZero();
            assertThat(empty.path("items").isEmpty()).isTrue();
            assertThat(empty.at("/stats/supplierCount").asLong()).isZero();
            assertThat(empty.at("/stats/orderCount").asLong()).isZero();
            assertThat(empty.at("/stats/totalAmount").decimalValue()).isZero();
            var export = admin.download(BASE + "/export" + query);
            try (var book = new XSSFWorkbook(new ByteArrayInputStream(export.body()))) {
                assertThat(book.getSheetAt(0).getLastRowNum()).isZero();
            }
        }
    }

    /** 页签共用关键词、票种和开票状态。列表、金额、税率和导出只覆盖选中业务。 */
    private void verifyTabCounts(Browser admin) throws Exception {
        verifyInvoiceKeywordScope(admin, "ISSUED");
        String base = BASE + "?status=ISSUED&invoiceType=VAT_NORMAL";
        // 申请早于进项登记，蓝票首次登记晚于进项。原件已经多次换件。
        jdbc.update("""
                UPDATE finance_supplier_invoice s JOIN finance_invoice_document d ON d.doc_type='BLUE'
                JOIN finance_invoice_request r ON r.request_no=d.request_no
                SET s.created_at=TIMESTAMPADD(MICROSECOND,-1,d.created_at),
                    r.created_at=TIMESTAMPADD(DAY,-1,d.created_at)
                WHERE s.payable_no='AP3792'
                """);
        var all = admin.read(base + "&size=1");
        assertThat(all.at("/items/0/businessType").asString()).isEqualTo("MERCHANT_ORDER");
        assertThat(admin.read(base + "&size=1&page=2").at("/items/0/requestNo").asString()).isEqualTo("AP3792");
        assertThat(all.path("total").asLong()).isEqualTo(2);
        assertThat(all.at("/stats/totalAmount").asInt()).isEqualTo(360);
        for (var type : List.of("MERCHANT_ORDER", "SUPPLIER_PAYABLE")) {
            var filtered = admin.read(base + "&businessType=" + type);
            assertThat(filtered.path("total").asLong()).isOne();
            assertThat(filtered.at("/items/0/businessType").asString()).isEqualTo(type);
            assertThat(filtered.at("/stats/orderCount").asLong()).isOne();
            assertThat(filtered.at("/stats/supplierCount").asLong()).isOne();
            assertThat(filtered.at("/stats/totalAmount").asInt()).isEqualTo(180);
            assertThat(filtered.path("stats").path("taxRates").size()).isOne();
            assertThat(filtered.at("/stats/taxRates/0/count").asLong()).isOne();
        }
        var empty = admin.read(base + "&keyword=AP3792&businessType=MERCHANT_ORDER");
        assertThat(empty.path("total").asLong()).isZero();
        assertThat(empty.path("items").isEmpty()).isTrue();
        assertThat(empty.at("/stats/totalAmount").asInt()).isZero();
        assertThat(empty.at("/stats/orderCount").asLong()).isZero();
        assertThat(empty.at("/stats/supplierCount").asLong()).isOne();
        assertThat(empty.path("stats").path("taxRates").isEmpty()).isTrue();
        assertThat(admin.read(BASE + "?status=ISSUED&invoiceType=VAT_SPECIAL")
                .at("/stats/supplierCount").asLong()).isZero();
    }

    /** 停用税率与票种编码相同，导出各列仍须读取各自字典中的历史名称。 */
    private void verifyExportDictionaries(Browser admin, String requestNo) throws Exception {
        jdbc.update("""
                INSERT INTO sys_dict_item(id,dict_type_id,dict_code,item_code,item_label,enabled)
                SELECT 379902,id,dict_code,'VAT_NORMAL','历史税率',0 FROM sys_dict_type WHERE dict_code='tax_rate'
                """);
        jdbc.update("UPDATE finance_invoice_request SET tax_rate='VAT_NORMAL' WHERE request_no=?", requestNo);
        var response = admin.download(BASE + "/export?status=ISSUED&keyword=" + requestNo);
        assertThat(response.statusCode()).isEqualTo(200);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(response.body()))) {
            var row = book.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("商户订单");
            assertThat(row.getCell(7).getStringCellValue()).isEqualTo("增值税普通发票");
            assertThat(row.getCell(8).getStringCellValue()).isEqualTo("历史税率");
            assertThat(row.getCell(10).getStringCellValue()).isEqualTo("已开票");
        }
    }

    /** 无蓝票的待补充申请保留，删除的红票不算冲销，生效红票同时排除列表与统计。 */
    private void verifyRedExclusion(Browser admin, String requestNo, String salesKey) throws Exception {
        jdbc.update("""
                INSERT INTO finance_invoice_request(id,request_no,user_no,invoice_type,title,total_amount,status)
                VALUES(3798,'KP37980','INV-USER','VAT_NORMAL','待补充申请',180,'NEED_SUPPLEMENT')
                """);
        jdbc.update("""
                INSERT INTO finance_invoice_document(id,request_no,doc_type,invoice_no,amount,status,red_for_invoice_no,deleted)
                VALUES(3799,?,'RED','FP37990',180,'ISSUED',?,1)
                """, requestNo, salesKey);
        String issued = BASE + "?status=ISSUED&keyword=" + requestNo;
        assertThat(admin.read(issued).at("/items/0/requestNo").asString()).isEqualTo(requestNo);
        jdbc.update("UPDATE finance_invoice_document SET deleted=0 WHERE invoice_no='FP37990'");
        var reversed = admin.read(issued);
        assertThat(reversed.path("items").isEmpty()).isTrue();
        assertThat(reversed.at("/stats/orderCount").asInt()).isZero();
        var pending = admin.read(BASE + "?status=PENDING");
        assertThat(pending.path("total").asInt()).isEqualTo(3);
        assertThat(pending.at("/stats/orderCount").asInt()).isOne();
        assertThat(pending.at("/stats/supplierCount").asInt()).isEqualTo(2);
        assertThat(pending.at("/stats/totalAmount").asInt()).isEqualTo(180 + 155 + 115);
        assertThat(pending.at("/items/0/requestNo").asString()).isEqualTo("KP37980");
        var first = admin.read(BASE + "?status=PENDING&size=2");
        var second = admin.read(BASE + "?status=PENDING&size=2&page=2");
        assertThat(first.at("/items/1/requestNo").asString()).isEqualTo("AP37952");
        assertThat(second.at("/items/0/requestNo").asString()).isEqualTo("AP37951");
        assertThat(second.path("items").size()).isOne();
        var orders = admin.read(BASE + "?status=PENDING&businessType=MERCHANT_ORDER");
        assertThat(orders.path("total").asInt()).isOne();
        assertThat(orders.at("/stats/totalAmount").asInt()).isEqualTo(180);
        assertThat(orders.at("/stats/supplierCount").asInt()).isEqualTo(2);

        // 普通更新或补资料不能顶到最前。把商户申请夹在两次标记之间，验证跨来源混排。
        jdbc.update("""
                UPDATE finance_supplier_payable SET invoice_pending_at =
                    CASE payable_no WHEN 'AP37952' THEN UTC_TIMESTAMP(6) + INTERVAL 1 DAY
                         ELSE UTC_TIMESTAMP(6) - INTERVAL 1 DAY END WHERE payable_no IN ('AP37951','AP37952')
                """);
        for (String search : List.of("", "&invoiceType=VAT_NORMAL", "&keyword=379")) {
            var mixed = BASE + "?status=PENDING&size=1" + search;
            assertThat(admin.read(mixed).at("/items/0/requestNo").asString()).isEqualTo("AP37952");
            assertThat(admin.read(mixed + "&page=2").at("/items/0/requestNo").asString()).isEqualTo("KP37980");
            assertThat(admin.read(mixed + "&page=3").at("/items/0/requestNo").asString()).isEqualTo("AP37951");
        }
    }

    /** 首次登记不填票号仍算已开。换件省略参数沿用，显式空值清空。历史原件保留当时票面。 */
    private void verifySupplierReplacements(Browser admin, String token, LocalDate date, String salesKey) throws Exception {
        String uploadPath = BASE + "/supplier/AP3792";
        String detail = BASE + "/AP3792";
        String bill = "finance/payables/AP3792";
        upload(token, uploadPath, 1, SALES_NUMBER, date, 409);
        upload(token, uploadPath, 1);
        assertThat(admin.read(detail).get("invoiceType").asString()).isEqualTo("VAT_NORMAL");
        assertBlankFace(admin.read(detail));
        var account = admin.read(bill).get("account");
        assertThat(account.path("invoiceStatus").asString()).isEqualTo("ISSUED");
        assertThat(account.path("invoiceNo").isNull()).isTrue();
        String internal = jdbc.queryForObject(
                "SELECT invoice_no FROM finance_supplier_invoice WHERE payable_no='AP3792'", String.class);
        assertThat(internal).startsWith("FP").isNotEqualTo(salesKey);
        upload(token, uploadPath, 2, SALES_NUMBER, date, 409);
        upload(token, uploadPath, 2, SUPPLIER_NUMBER, date, 200);
        assertFace(admin.read(detail), SUPPLIER_NUMBER, date);
        assertThat(admin.read(bill).at("/account/invoiceNo").asString()).isEqualTo(SUPPLIER_NUMBER);
        upload(token, uploadPath, 3);
        assertFace(admin.read(detail), SUPPLIER_NUMBER, date);
        upload(token, uploadPath, 4, "", null, 200);
        var cleared = admin.read(detail);
        assertBlankFace(cleared);
        assertThat(admin.read(bill).at("/account/invoiceNo").isNull()).isTrue();
        var history = cleared.get("files");
        assertThat(history.size()).isEqualTo(4);
        assertBlankFace(history.get(0));
        assertFace(history.get(1), SUPPLIER_NUMBER, date);
        assertFace(history.get(2), SUPPLIER_NUMBER, date);
        assertBlankFace(history.get(3));
        assertFileLink(internal);
        assertThat(jdbc.queryForObject("SELECT invoice_no FROM finance_supplier_invoice WHERE payable_no='AP3792'",
                String.class)).isEqualTo(internal);
    }

    private void verifySalesReplacements(Browser admin, String token, String path, LocalDate date, String key) throws Exception {
        upload(token, path + "/file", 4);
        assertFace(admin.read(path), SALES_NUMBER, date);
        upload(token, path + "/file", 5, "", null, 200);
        var cleared = admin.read(path);
        assertBlankFace(cleared);
        var history = cleared.get("files");
        assertThat(history.size()).isEqualTo(4);
        assertBlankFace(history.get(0));
        assertFace(history.get(1), SALES_NUMBER, date);
        assertFace(history.get(2), SALES_NUMBER, date);
        assertBlankFace(history.get(3));
        assertFileLink(key);
        assertThat(jdbc.queryForObject(
                "SELECT invoice_no FROM finance_invoice_document_order WHERE order_no='DD3793'", String.class))
                .isEqualTo(key);
    }

    private void assertFileLink(String key) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_invoice_file_version WHERE invoice_no=? AND deleted=0",
                Integer.class, key)).isEqualTo(4);
    }

    private static void assertBlankFace(JsonNode value) {
        assertThat(value.path("invoiceNo").isNull()).isTrue();
        assertThat(value.path("issuedAt").isNull()).isTrue();
    }

    private static void assertFace(JsonNode value, String number, LocalDate date) {
        assertThat(value.path("invoiceNo").asString()).isEqualTo(number);
        assertThat(Instant.parse(value.path("issuedAt").asString()).atZone(BEIJING).toLocalDate()).isEqualTo(date);
    }

    /** 旧进项票和新票共用同一展示口径。同号但供应商不符时，两个入口均不得带出别家的票。 */
    private static void assertInvoiceHeaders(org.apache.poi.ss.usermodel.Sheet sheet) {
        assertThat(sheet.getRow(0)).extracting(c -> c.getStringCellValue())
                .containsExactly("发票申请单", "业务类型", "申请方", "关联单号", "发票抬头", "纳税人识别号",
                        "开票金额", "发票类型", "税率", "发票号码", "状态");
    }

    private void verifySupplierInvoiceViews(Browser admin, String token, LocalDate date) throws Exception {
        String invoices = BASE + "?status=ISSUED&businessType=SUPPLIER_PAYABLE&keyword=AP3792";
        String payables = "finance/payables?keyword=AP3792";
        assertBlankFace(admin.read(invoices).at("/items/0"));
        jdbc.update("UPDATE supply_supplier SET short_name='专业器材' WHERE supplier_code='SUP-INV'");
        String correctedNumber = "06009876543210123456";
        upload(token, BASE + "/supplier/AP3792", 5, correctedNumber, date, 200);
        for (String state : List.of("ISSUED", "UPLOADED", "VERIFIED")) {
            jdbc.update("UPDATE finance_supplier_invoice SET status=? WHERE payable_no='AP3792'", state);
            var invoice = admin.read(invoices).at("/items/0");
            var bill = admin.read(payables).at("/items/0");
            assertThat(invoice.path("payableNo").asString()).isEqualTo("AP3792");
            assertThat(invoice.path("status").asString()).isEqualTo("ISSUED");
            assertThat(bill.path("invoiceStatus").asString()).isEqualTo("ISSUED");
            assertFace(invoice, correctedNumber, date);
            assertThat(bill.path("invoiceNo").asString()).isEqualTo(correctedNumber);
        }
        var export = admin.download(BASE + "/export?status=ISSUED&businessType=SUPPLIER_PAYABLE&keyword=AP3792");
        assertThat(export.statusCode()).isEqualTo(200);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(export.body()))) {
            var sheet = book.getSheetAt(0);
            assertInvoiceHeaders(sheet);
            var row = sheet.getRow(1);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("-");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("供应商账款");
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("专业器材");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("AP3792");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("专业台球器材");
            assertThat(row.getCell(5).getStringCellValue()).isEqualTo("-");
            assertThat(row.getCell(6).getNumericCellValue()).isEqualTo(180);
            assertThat(row.getCell(8).getNumericCellValue()).isEqualTo(0.13);
            assertThat(row.getCell(9).getStringCellValue()).isEqualTo(correctedNumber);
        }
        verifyClosedSupplierInvoice(admin, token, invoices);
        jdbc.update("UPDATE finance_supplier_invoice SET supplier_code='SUP-OTHER' WHERE payable_no='AP3792'");
        assertThat(admin.read(invoices).path("total").asInt()).isZero();
        // 错归属的原件不允许显示，也不得凭空转成待开票。
        assertThat(admin.get(BASE + "/AP3792").statusCode()).isEqualTo(404);
        assertThat(admin.get(BASE + "/AP3792/files/1").statusCode()).isEqualTo(404);
        assertThat(admin.read(payables).at("/items/0/invoiceStatus").asString()).isEqualTo("NOT_APPLIED");
        assertThat(admin.read("finance/payables?invoiceStatus=ISSUED").path("total").asLong()).isZero();
        var unmatched = admin.read("finance/payables?invoiceStatus=PENDING&status=OPEN");
        assertThat(unmatched.path("total").asLong()).isOne();
        assertThat(unmatched.at("/items/0/payableNo").asString()).isEqualTo("AP37951");
        assertThat(unmatched.at("/summary/pendingInvoiceCount").asLong()).isOne();
        assertThat(unmatched.at("/summary/closedCount").asLong()).isOne();
        assertThat(admin.read("finance/payables/AP3792").at("/account/invoiceNo").isNull()).isTrue();
    }

    private void verifyClosedSupplierInvoice(Browser admin, String token, String invoices) throws Exception {
        String path = BASE + "/AP3792";
        var before = admin.read(path);
        assertThat(before.path("actions").toString()).contains("invoiceDone.replace");
        jdbc.update("UPDATE finance_supplier_payable SET status='CLOSED',version=version+1 WHERE payable_no='AP3792'");
        var detail = admin.read(path);
        for (var row : List.of(admin.read(invoices).at("/items/0"), detail)) {
            assertThat(row.path("actions").toString()).contains("invoiceDone.preview").doesNotContain("invoiceDone.replace");
        }
        assertThat(detail.at("/files/0/url").asString()).isNotBlank();
        int version = detail.path("version").asInt();
        for (String endpoint : List.of(path + "/file", BASE + "/supplier/AP3792")) {
            assertThat(upload(token, endpoint, version, null, null, 409)).contains("供应商账款已关闭");
        }
        var unchanged = admin.read(path);
        assertThat(unchanged.path("version").asInt()).isEqualTo(version);
        assertThat(unchanged.path("files").size()).isEqualTo(before.path("files").size());
        jdbc.update("UPDATE finance_supplier_payable SET status='OPEN',version=version+1 WHERE payable_no='AP3792'");
    }

    private String apply(String key) {
        return commands.apply(3790, key, List.of("DD3793"), PROFILE).requestNo();
    }

    private String send(String token, String path, String method, Object body, int status) throws Exception {
        return send(token, path, method, body, status, UUID.randomUUID().toString());
    }

    private String send(String token, String path, String method, Object body, int status, String key) throws Exception {
        var req = HttpRequest.newBuilder(uri(path)).header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key).header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        var result = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(status);
        return result.body();
    }

    /** 原件上传接口允许 PDF，供应商账款入口只允许图片。 */
    private String pdf(String token, String path, int version, String content, int expected) throws Exception {
        return pdf(token, path, version, content, expected, UUID.randomUUID().toString());
    }

    private String pdf(String token, String path, int version, String content, int expected, String key) throws Exception {
        var req = HttpRequest.newBuilder(uri(path + "?version=" + version)).header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key).header("Content-Type", "multipart/form-data; boundary=invoice")
                .POST(HttpRequest.BodyPublishers.ofString("--invoice\r\nContent-Disposition: form-data; name=\"file\"; filename=\"invoice.pdf\"\r\n"
                        + "Content-Type: application/pdf\r\n\r\n" + content + "\r\n--invoice--\r\n")).build();
        var result = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(path + " " + result.body()).isEqualTo(expected);
        return result.body();
    }

    private void upload(String token, String path, int version) throws Exception {
        upload(token, path, version, null, null, 200);
    }

    /** null 票号表示只换原件而省略两个参数。空字符串表示用户主动清空两个票面字段。 */
    private String upload(String token, String path, int version, String number, LocalDate date, int status) throws Exception {
        return upload(token, path, version, number, date, status, UUID.randomUUID().toString());
    }

    private String upload(String token, String path, int version, String number, LocalDate date, int status, String key) throws Exception {
        var png = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aA5kAAAAASUVORK5CYII=");
        String parameters = number == null ? "" : "&invoiceNo=" + number + "&issuedAt=" + (date == null ? "" : date);
        if (path.endsWith("/reversals")) parameters += "&printedNo=NET3793&amount=19.99&reason=return";
        var req = HttpRequest.newBuilder(uri(path + "?version=" + version + parameters)).header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key).header("Content-Type", "multipart/form-data; boundary=invoice")
                .POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(
                        "--invoice\r\nContent-Disposition: form-data; name=\"file\"; filename=\"invoice.png\"\r\nContent-Type: image/png\r\n\r\n"),
                        HttpRequest.BodyPublishers.ofByteArray(png), HttpRequest.BodyPublishers.ofString("\r\n--invoice--\r\n"))).build();
        var result = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(path + " " + result.body()).isEqualTo(status);
        return result.body();
    }

    private void seed() {
        jdbc.update("INSERT INTO identity_user(id,user_no,display_name,status) VALUES (3790,'INV-USER','俱乐部负责人','ACTIVE')");
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,
                    payable_amount,status,pay_expire_at,current_price_version_no,freight_amount,created_at,paid_at)
                VALUES (3793,'DD3793','PERSONAL','CASH','INV-USER',180,0,180,'COMPLETED',UTC_TIMESTAMP(6),1,0,
                    UTC_TIMESTAMP(6)-INTERVAL 3 MINUTE,UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE)
                """);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (3794,'DD3793',1,'SYSTEM_QUOTE',180,1,180)
                """);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,receivable_amount,received_amount,status)
                VALUES (3795,'AR3795','DD3793',180,180,'PAID')
                """);
    }

    private void collect() {
        jdbc.update("""
                INSERT INTO finance_receipt(id,receipt_no,pay_channel,bank_serial_no,amount,unallocated_amount,status,received_at)
                VALUES (3796,'SK3796','WECHAT','WX-INV',180,0,'CONFIRMED',UTC_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO finance_receipt_allocation(id,receipt_no,receivable_no,allocated_amount,alloc_type)
                VALUES (3797,'SK3796','AR3795',180,'ALLOCATE')
                """);
    }
}
