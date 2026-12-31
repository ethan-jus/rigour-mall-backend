package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.finance.ledger.LedgerFilter;
import com.rigour.mall.usecase.finance.ledger.LedgerQueries;
import com.rigour.mall.integration.cos.FinanceObjectStorage;
import com.rigour.mall.usecase.finance.ledger.CashPaymentSettlement;
import java.io.ByteArrayInputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** 真实 HTTP、MySQL、Redis 联动，私有对象存储使用内存替身，避免上传测试文件到公司桶。 */
class FinanceLedgerWorkflowTest extends AdminHttpTestSupport {
    private static final String AR = "finance/receivables";
    private static final String AP = "finance/payables";
    private static final List<String> AR_HEADERS = List.of("账款编号", "订单编号", "俱乐部", "下单用户", "支付方式",
            "应收金额", "已收金额", "未收金额", "账期到期日", "逾期天数", "收款状态", "付款时间");
    private static final List<String> AP_HEADERS = List.of("账款编号", "供应商", "采购商品", "应付金额", "已付金额",
            "未付金额", "结算方式", "付款到期日", "税率", "付款状态");
    private final HttpClient http = HttpClient.newHttpClient();
    @Autowired FinanceLedgers ledgers;
    @Autowired LedgerQueries queries;
    @Autowired StaffPlatform staff;
    @Autowired TransactionTemplate transactions;
    @Autowired CashPaymentSettlement settlement;
    @MockitoBean FinanceObjectStorage storage;

    @Test
    void openApiDistinguishesLedgerAmountsAndApplicants() throws Exception {
        var request = HttpRequest.newBuilder(uri("").resolve("/v3/api-docs")).GET().build();
        var result = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).isEqualTo(200);
        var schemas = json.readTree(result.body()).at("/components/schemas");
        var ar = schemas.at("/ReceivableRow/properties");
        var ap = schemas.at("/PayableRow/properties");
        assertThat(ar.at("/amount/description").asString()).contains("原应收减已冲减金额").doesNotContain("应付");
        assertThat(ar.at("/paidAmount/description").asString()).contains("累计核销").doesNotContain("已付");
        assertThat(ar.at("/unpaidAmount/description").asString()).contains("应收净额减累计核销金额");
        assertThat(ap.at("/amount/description").asString()).contains("采购验收单", "应付总额").doesNotContain("应收");
        assertThat(ap.at("/paidAmount/description").asString()).contains("累计已付").doesNotContain("核销");
        assertThat(ap.at("/unpaidAmount/description").asString()).contains("应付总额减累计已付金额");
        assertThat(schemas.at("/InvoiceView/properties/applicant/description").asString())
                .contains("会员昵称", "俱乐部", "业务编号", "供应商");
        assertThat(schemas.at("/InvoiceView/properties/orderNos/description").asString())
                .contains("仅关联一个销售订单", "应付单号");
    }

    @Test
    void postingReconcilesRealTransactionsAndRetainsPrivateEvidence() throws Exception {
        seed();
        var signatures = new AtomicInteger();
        when(storage.upload(anyString(), anyString(), anyString(), anyLong(), any()))
                .thenReturn("local/receivable/credit.png", "local/payable/receipt.png", "local/payable/supplement.png");
        when(storage.sign(anyString())).thenAnswer(call -> "https://test.invalid/" + signatures.incrementAndGet());
        var admin = new Browser();
        assertThat(admin.get(AR).statusCode()).isEqualTo(401);
        admin.login("developer", BOOTSTRAP, 200);
        var token = login("developer", BOOTSTRAP);
        permissions(admin);
        verifyMissingAgreement(admin, token);
        verifyOriginalReceivable(admin, token);
        verifyOverdueAmount(admin);
        collect(admin, token);
        pay(admin, token);
        exactLargeAmount(admin, token);
        verifySnapshotExport();
    }

    private void exactLargeAmount(Browser admin, String token) throws Exception {
        jdbc.update("""
                INSERT INTO finance_supplier_payable(id,payable_no,supplier_code,payable_amount)
                VALUES (39643,'AP39643','SUP-QA',70368744177664.01)
                """);
        var amount = "70368744177664.01";
        export(admin, AP + "/export?keyword=AP39643", AP_HEADERS, row ->
                assertThat(row.getCell(3).getStringCellValue()).isEqualTo(amount));
        post(token, AP + "/AP39643/confirm", "exact-cent", Map.of("version", 1,
                "transactionNo", "BK-BIG-01", "amount", amount), 200);
        assertThat(jdbc.queryForObject("SELECT paid_amount FROM finance_supplier_payable WHERE id=39643",
                java.math.BigDecimal.class)).isEqualByComparingTo(amount);
    }

    /** 先读 200 笔，再让另一个事务关闭第一笔和最后一笔。同份导出必须保持查询时点。 */
    private void verifySnapshotExport() {
        jdbc.update("""
                INSERT INTO finance_supplier_payable(id,payable_no,supplier_code,payable_amount,created_at)
                WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 201)
                SELECT 710000+i,CONCAT('AP',710000+i),'SUP-QA',10,
                       CASE WHEN i=1 THEN UTC_TIMESTAMP(6) + INTERVAL 2 SECOND
                            WHEN i=201 THEN UTC_TIMESTAMP(6) - INTERVAL 2 SECOND ELSE UTC_TIMESTAMP(6) END FROM n
                """);
        var actor = new Actor(staff.access("developer"), "127.0.0.1");
        var filter = new LedgerFilter("AP71", LedgerStatus.OPEN, null, null, null, 1, 20);
        var rows = new java.util.LinkedHashSet<String>();
        var total = queries.exportPayables(actor, filter, row -> {
            assertThat(rows.add(row.payableNo())).isTrue();
            if (rows.size() == 200) {
                assertThat(CompletableFuture.supplyAsync(() -> jdbc.update("""
                        UPDATE finance_supplier_payable SET status='CLOSED' WHERE id IN (710001,710201)
                        """)).orTimeout(10, TimeUnit.SECONDS).join()).isEqualTo(2);
            }
        });
        assertThat(total).isEqualTo(201);
        assertThat(rows).hasSize(201).startsWith("AP710001", "AP710200").endsWith("AP710002", "AP710201");
        assertThat(queries.exportPayables(actor, filter, row -> {})).isEqualTo(199);

        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,receivable_amount,created_at)
                WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 204)
                SELECT 720000+i,CONCAT('AR',720000+i),CONCAT('DD',720000+i),10,
                       CASE WHEN i=1 THEN UTC_TIMESTAMP(6) + INTERVAL 2 SECOND
                            WHEN i=204 THEN UTC_TIMESTAMP(6) - INTERVAL 2 SECOND ELSE UTC_TIMESTAMP(6) END FROM n
                """);
        var incoming = new LedgerFilter("AR72", LedgerStatus.OPEN, null, null, null, 1, 20);
        rows.clear();
        // 编号最小的最新，编号最大的跨到第二批，中间同刻按主键倒序。
        var ordered = new java.util.ArrayList<String>();
        var arTotal = queries.exportReceivables(actor, incoming, row -> {
            ordered.add(row.receivableNo());
            assertThat(rows.add(row.receivableNo())).isTrue();
            if (rows.size() == 200) {
                assertThat(CompletableFuture.supplyAsync(() -> jdbc.update("""
                        UPDATE finance_receivable SET status='CLOSED' WHERE id IN (720001,720204)
                        """)).orTimeout(10, TimeUnit.SECONDS).join()).isEqualTo(2);
            }
        });
        assertThat(arTotal).isEqualTo(204);
        var expected = new java.util.ArrayList<String>();
        expected.add("AR720001");
        for (int id = 720203; id >= 720002; id--) expected.add("AR" + id);
        expected.add("AR720204");
        assertThat(ordered).containsExactlyElementsOf(expected);
        assertThat(queries.exportReceivables(actor, incoming, row -> {})).isEqualTo(202);
    }

    private void permissions(Browser admin) throws Exception {
        admin.write("POST", "system/roles", Map.of("code", "AR_VIEW", "name", "应收查看", "enabled", true,
                "grants", List.of(grant("receivables", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("ar-view", 1L, "AR_VIEW"), 201);
        var reader = new Browser();
        reader.login("ar-view", EMPLOYEE_PASSWORD, 200);
        assertThat(reader.read(AR + "/AR39632").at("/account/canConfirm").asBoolean()).isFalse();
        assertThat(reader.read(AR + "/AR39632").at("/account/confirmBlockReason").asString()).contains("权限");
        assertThat(reader.read(AR + "/AR39632").at("/account/receiptWarning").asString()).contains("缺少已签合同");
        assertThat(reader.get(AP).statusCode()).isEqualTo(403);
        assertThat(reader.get(AR + "/export").statusCode()).isEqualTo(403);
        post(login("ar-view", EMPLOYEE_PASSWORD), AR + "/AR39632/confirm", "reader",
                confirmation(1, "BK-QA-001", 180), 403);
    }

    /** 故意缺少合同的历史异常单，单笔、批量、列表和详情必须一致拦截。 */
    private void verifyMissingAgreement(Browser admin, String token) throws Exception {
        assertThat(admin.read(AR + "/AR39631").at("/account/receiptWarning").asString()).contains("缺少可核验");
        var path = AR + "/AR39632";
        var account = admin.read(path).path("account");
        assertThat(account.path("canConfirm").asBoolean()).isFalse();
        assertThat(account.path("receiptWarning").asString()).contains("缺少已签合同");
        assertThat(admin.read(AR + "?keyword=AR39632").at("/items/0")).isEqualTo(account);
        post(token, path + "/confirm", "missing-contract", confirmation(1, "BK-QA-001", 180), 409);
        var item = Map.of("receivableNo", "AR39632", "version", 1, "transactionNo", "BK-QA-001", "amount", 180);
        post(token, AR + "/batch-confirm", "missing-contract-batch", Map.of("items", List.of(item)), 409);
        assertThat(count("finance_receipt")).isZero();
        assertThat(ledgers.confirmed("AR39632")).isFalse();

        export(admin, AR + "/export?payMode=CREDIT&status=OPEN", AR_HEADERS, row ->
                assertThat(row.getCell(10).getStringCellValue()).isEqualTo("待收款"));

        // 后续正常场景模拟签署已经完成。日期与应收均从北京时间下单日计算。
        jdbc.update("""
                INSERT INTO contract_order_agreement(id,contract_no,order_no,club_code,template_code,template_version_no,
                    contract_amount,credit_days,due_date,status,signed_at,signer_user_no,sign_mode,signature_image,signed_pdf)
                SELECT 39635,'HT39612',o.order_no,o.club_code,'CT-30',1,o.payable_amount,o.credit_term_days,
                    DATE(o.created_at + INTERVAL 8 HOUR) + INTERVAL 30 DAY,'SIGNED',o.created_at - INTERVAL 1 SECOND,
                    o.user_no,'HANDWRITING',JSON_OBJECT('file_key','test/HT39612.png','url',''),
                    JSON_OBJECT('file_key','test/HT39612.pdf','url','')
                FROM trade_order o WHERE o.id=39612
                """);
    }

    /** 原始金额异常不能当成合法的售后调减，即使提交金额与异常余额完全一致。 */
    private void verifyOriginalReceivable(Browser admin, String token) throws Exception {
        String path = AR + "/AR39632";
        for (int amount : List.of(179, 181)) {
            jdbc.update("UPDATE finance_receivable SET receivable_amount=? WHERE id=39632", amount);
            assertThat(admin.read(path).at("/account/canConfirm").asBoolean()).isFalse();
            assertThat(admin.read(AR + "?keyword=AR39632").at("/items/0/canConfirm").asBoolean()).isFalse();
            String serial = "BK-AR-" + amount;
            post(token, path + "/confirm", "wrong-ar-" + amount, confirmation(1, serial, amount), 409);
            var item = Map.of("receivableNo", "AR39632", "version", 1, "transactionNo", serial, "amount", amount);
            post(token, AR + "/batch-confirm", "wrong-batch-" + amount, Map.of("items", List.of(item)), 409);
            assertThat(count("finance_receipt")).isZero();
            assertThat(count("finance_receipt_allocation")).isZero();
        }
        jdbc.update("UPDATE finance_receivable SET receivable_amount=180 WHERE id=39632");
        assertThat(admin.read(path).at("/account/canConfirm").asBoolean()).isTrue();
    }

    private void collect(Browser admin, String token) throws Exception {
        assertThat(admin.read(AR + "?keyword=" + "%C4%B0".repeat(51)).get("total").asLong()).isZero();
        var tooLong = admin.write("GET", AR + "?keyword=" + "x".repeat(101), null, 400);
        assertThat(tooLong.at("/errors/0/field").asString()).isEqualTo("keyword");
        assertThat(tooLong.path("reasonCode").isString()).isTrue();
        assertThat(tooLong.path("reasonCode").asString()).isEqualTo("72000094");
        assertThat(tooLong.path("reason").asString()).isEqualTo("KEYWORD_TOO_LONG");
        assertThat(tooLong.path("detail").asString()).isEqualTo("搜索关键词不能超过 100 个字符");
        var accounts = admin.read(AR + "?keyword=AR3963&size=1");
        assertThat(accounts.get("total").asInt()).isEqualTo(2);
        assertThat(accounts.at("/summary/unpaidAmount").asDouble()).isEqualTo(180);
        assertThat(accounts.at("/summary/openCount").asInt()).isEqualTo(2);
        var first = admin.read(AR + "?size=1");
        var second = admin.read(AR + "?size=1&page=2&status=OPEN");
        assertThat(first.get("summary")).isEqualTo(accounts.get("summary"));
        assertThat(second.get("summary")).isEqualTo(first.get("summary"));
        assertThat(second.at("/items/0/receivableNo")).isNotEqualTo(first.at("/items/0/receivableNo"));
        assertThat(admin.read(AR + "?page=3&size=1").path("items").isEmpty()).isTrue();
        assertThat(admin.read(AR + "/AR39631").at("/account/canConfirm").asBoolean()).isFalse();
        assertThat(admin.read(AR + "/AR39631").at("/account/confirmBlockReason").asString()).contains("自动核销");
        assertThat(admin.read(AR + "/AR39632").at("/account/canConfirm").asBoolean()).isTrue();
        export(admin, AR + "/export?payMode=CASH&status=OPEN", AR_HEADERS, row -> {
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("AR39631");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("DD39611");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("现金支付");
            amounts(row, 5, 180, 0, 180);
            assertThat(row.getCell(8).getCellType()).isEqualTo(CellType.BLANK);
            assertThat(row.getCell(11).getCellType()).isEqualTo(CellType.BLANK);
        });
        post(token, AR + "/AR39631/confirm", "no-channel", confirmation(1, "WX-QA-001", 180), 409);
        jdbc.update("""
                INSERT INTO finance_payment_txn
                    (id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                VALUES (39650,'ZF39650','DD39611','WECHAT','WX-QA-001',180,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 2 MINUTE,1)
                """);
        assertThatThrownBy(() -> settlement.settle("DD39611", "WX-QA-001")).isInstanceOf(BizException.class);
        jdbc.update("UPDATE trade_order SET paid_at=UTC_TIMESTAMP(6)+INTERVAL 1 DAY WHERE order_no='DD39611'");
        assertThatThrownBy(() -> settlement.settle("DD39611", "WX-QA-001")).isInstanceOf(BizException.class);
        jdbc.update("UPDATE trade_order SET paid_at=UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE WHERE order_no='DD39611'");
        assertThat(admin.read(AR + "/AR39631").at("/account/canConfirm").asBoolean()).isFalse();
        post(token, AR + "/AR39631/confirm", "no-manual", confirmation(1, "WX-QA-001", 180), 409);
        assertThat(admin.read(AR + "/AR39631").at("/account/transactionNo").asString()).isEqualTo("WX-QA-001");
        post(token, AR + "/AR39632/confirm", "partial", confirmation(1, "BK-QA-001", 1), 400);
        post(token, AR + "/AR39632/confirm", "wrong-channel", confirmation(1, "WX-QA-001", 180), 409);
        upload(token, AR + "/AR39631", 409);
        jdbc.update("UPDATE trade_order SET status='PENDING_SIGN' WHERE order_no='DD39612'");
        assertThat(admin.read(AR + "/AR39632").at("/account/confirmBlockReason").asString()).contains("待签署");
        upload(token, AR + "/AR39632", 409);
        verifyNoInteractions(storage);
        jdbc.update("UPDATE trade_order SET status='COMPLETED' WHERE order_no='DD39612'");
        verifyCollectionConflicts(admin, token);
        verifyPendingReturn(admin, token);
        var voucher = upload(token, AR + "/AR39632");
        var credit = Map.of("receivableNo", "AR39632", "version", 1, "transactionNo", "BK-QA-001", "amount", 180,
                "fileKeys", List.of(voucher));
        var wrong = Map.of("receivableNo", "AR39631", "version", 1, "transactionNo", "WRONG", "amount", 180);
        post(token, AR + "/batch-confirm", "wrong", Map.of("items", List.of(credit, wrong)), 409);
        assertThat(ledgers.confirmed("AR39632")).isFalse();
        var numbers = List.of("DD39611", "DD39612");
        transactions.executeWithoutResult(tx -> assertThat(ledgers.lockByOrders(numbers)).isEmpty());
        var cash = Map.of("receivableNo", "AR39631", "version", 1, "transactionNo", "WX-QA-001", "amount", 180);
        var mixed = Map.of("items", List.of(credit, cash));
        post(token, AR + "/batch-confirm", "mixed", mixed, 409);
        var batch = Map.of("items", List.of(credit));
        jdbc.update("""
                INSERT INTO finance_receivable_part(id,receivable_no,part_amount,due_date)
                VALUES (39633,'AR39632',60,UTC_DATE()),(39634,'AR39632',119,UTC_DATE())
                """);
        post(token, AR + "/batch-confirm", "mismatch", batch, 409);
        assertThat(count("finance_receipt")).isZero();
        jdbc.update("UPDATE finance_receivable_part SET part_amount=120 WHERE id=39634");
        verifyCash(admin);
        verifyReceiptTotals(admin);
        assertThat(post(token, AR + "/batch-confirm", "valid", batch, 200).get("confirmedCount").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM finance_receivable_part WHERE receivable_no='AR39632'
                  AND status='PAID' AND part_amount=paid_amount AND updated_by IS NOT NULL
                """, Long.class)).isEqualTo(2L);
        post(token, AR + "/batch-confirm", "valid", batch, 200);
        post(token, AR + "/batch-confirm", "valid", mixed, 409);
        assertThat(count("finance_payment_txn")).isEqualTo(3);
        assertThat(count("finance_receipt")).isEqualTo(2);
        assertThat(ledgers.confirmed("AR39632")).isTrue();
        assertThat(ledgers.confirmed("AR39631")).isTrue();
        transactions.executeWithoutResult(tx -> assertThat(ledgers.lockByOrders(numbers)).containsOnlyKeys(numbers));
        // 让较小编号的确认时间更晚，验证普通分页与筛选共用确认时间。
        jdbc.update("""
                UPDATE finance_receipt_allocation SET allocated_at=UTC_TIMESTAMP(6) - INTERVAL 1 DAY
                WHERE receivable_no='AR39632'
                """);
        assertThat(admin.read(AR + "?size=1").at("/items/0/receivableNo").asString()).isEqualTo("AR39631");
        assertThat(admin.read(AR + "?keyword=AR3963&status=PAID&size=1&page=2")
                .at("/items/0/receivableNo").asString()).isEqualTo("AR39632");
        var received = admin.read(AR + "/AR39632");
        assertThat(received.at("/history/0/attachments/0/file_key").asString()).isEqualTo(voucher);
        assertThat(received.at("/history/0/transactionNo").asString()).isEqualTo("BK-QA-001");
        assertThat(received.at("/account/paymentTxnNo").isNull()).isTrue();
        assertThat(received.at("/account/transactionNo")).isEqualTo(received.at("/history/0/transactionNo"));
        assertThat(received.at("/account/transactionAmount").asInt()).isEqualTo(180);
        assertThat(received.at("/account/canConfirm").asBoolean()).isFalse();
        assertThat(admin.read(AR + "?keyword=AR39632").at("/items/0")).isEqualTo(received.get("account"));
        assertThat(received.at("/account/confirmedAt")).isEqualTo(received.at("/history/0/confirmedAt"));
        assertThat(admin.read(AR + "?status=OPEN").at("/summary/paidCount").asInt()).isEqualTo(2);
        export(admin, AR + "/export?payMode=CREDIT&status=PAID", AR_HEADERS, row -> {
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("AR39632");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("DD39612");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("账期支付");
            amounts(row, 5, 180, 180, 0);
            assertThat(row.getCell(8).getCellStyle().getDataFormatString()).isEqualTo("yyyy-mm-dd");
            assertThat(row.getCell(8).getLocalDateTimeCellValue().toLocalDate().toString())
                    .isEqualTo(received.at("/account/dueDate").asString());
            assertThat(row.getCell(9).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(row.getCell(9).getNumericCellValue()).isZero();
            assertThat(row.getCell(10).getStringCellValue()).isEqualTo("已收款");
            var time = Instant.parse(received.at("/account/confirmedAt").asString()).atZone(ZoneId.of("Asia/Shanghai"));
            assertThat(row.getCell(11).getCellStyle().getDataFormatString()).isEqualTo("yyyy-mm-dd hh:mm:ss");
            assertThat(row.getCell(11).getLocalDateTimeCellValue()).isEqualTo(time.toLocalDateTime().withNano(0));
        });
        // 旧记录可能只留已收状态，不能由它推定存在唯一有效流水。
        jdbc.update("UPDATE finance_receipt_allocation SET allocated_amount=179 WHERE receivable_no='AR39632'");
        assertThat(admin.read(AR + "/AR39632").at("/account/transactionNo").isNull()).isTrue();
        jdbc.update("UPDATE finance_receipt_allocation SET allocated_amount=180 WHERE receivable_no='AR39632'");
        jdbc.update("""
                INSERT INTO finance_receipt_allocation(id,receipt_no,receivable_no,allocated_amount,alloc_type,reversed_from_id)
                SELECT 39666,receipt_no,receivable_no,-180,'REVERSE',id FROM finance_receipt_allocation
                WHERE receivable_no='AR39632'
                """);
        var reversed = admin.read(AR + "/AR39632");
        assertThat(reversed.at("/account/transactionNo").isNull()).isTrue();
        assertThat(reversed.at("/account/transactionAmount").isNull()).isTrue();
        assertThat(reversed.path("history").isEmpty()).isTrue();
    }

    /** 同时存在已收现金和待收账期，库内分页和跨域关键词筛选必须使用相同口径。 */
    private void verifyReceiptTotals(Browser admin) throws Exception {
        var open = admin.read(AR + "?status=OPEN").path("summary");
        assertThat(open.path("totalAmount").asInt()).isEqualTo(180);
        assertThat(open.path("paidAmount").asInt()).isZero();
        assertThat(open.path("unpaidAmount").asInt()).isEqualTo(180);
        assertThat(open.path("paidCount").asInt()).isOne();
        assertThat(open.path("openCount").asInt()).isOne();
        var paid = admin.read(AR + "?status=PAID").path("summary");
        assertThat(paid.path("totalAmount").asInt()).isEqualTo(180);
        assertThat(paid.path("paidAmount").asInt()).isEqualTo(180);
        assertThat(paid.path("unpaidAmount").asInt()).isZero();
        assertThat(admin.read(AR + "?keyword=AR3963&status=OPEN").path("summary")).isEqualTo(open);
        assertThat(admin.read(AR + "?keyword=AR3963&status=PAID").path("summary")).isEqualTo(paid);
        var credit = admin.read(AR + "?payMode=CREDIT&status=PAID").path("summary");
        assertThat(credit.path("openCount").asInt()).isOne();
        assertThat(credit.path("paidCount").asInt()).isZero();
        assertThat(credit.path("totalAmount").asInt()).isZero();
        assertThat(credit.path("unpaidAmount").asInt()).isZero();
    }

    private void verifyCollectionConflicts(Browser admin, String token) throws Exception {
        var path = AR + "/AR39632";
        jdbc.update("UPDATE trade_order SET status='PENDING_PAY',paid_at=UTC_TIMESTAMP(6) WHERE id=39612");
        assertThat(admin.read(path).at("/account/confirmBlockReason").asString()).contains("未放行");
        post(token, path + "/confirm", "not-released", confirmation(1, "BK-QA-001", 180), 409);
        jdbc.update("UPDATE trade_order SET status='TO_SHIP',paid_at=NULL WHERE id=39612");
        assertThat(admin.read(path).at("/account/canConfirm").asBoolean()).isTrue();

        jdbc.update("""
                INSERT INTO finance_payment_txn
                    (id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                VALUES (39652,'ZF39652','DD39612','WECHAT','WX-QA-002',180,'RECONCILE_NEEDED',UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE,1)
                """);
        var blocked = admin.read(path).path("account");
        assertThat(blocked.path("confirmBlockReason").asString()).contains("流水异常");
        assertThat(blocked.path("canConfirm").asBoolean()).isFalse();
        assertThat(admin.read(AR + "?keyword=AR39632").at("/items/0")).isEqualTo(blocked);
        upload(token, path, 409);
        verifyNoInteractions(storage);
        post(token, path + "/confirm", "unverified", confirmation(1, "BK-QA-001", 180), 409);
        jdbc.update("UPDATE finance_payment_txn SET status='SUCCEEDED' WHERE id=39652");
        assertThat(admin.read(path).at("/account/transactionNo").asString()).isEqualTo("WX-QA-002");
        jdbc.update("""
                INSERT INTO finance_refund_txn(id,refund_no,payment_txn_no,order_no,channel,refund_amount,status)
                VALUES (39653,'TK39653','ZF39652','DD39612','WECHAT',180,'PENDING')
                """);
        var credit = Map.of("receivableNo", "AR39632", "version", 1, "transactionNo", "BK-QA-001", "amount", 180);
        post(token, AR + "/batch-confirm", "refunding", Map.of("items", List.of(credit)), 409);
        jdbc.update("UPDATE finance_refund_txn SET status='SUCCEEDED' WHERE id=39653");
        assertThat(admin.read(path).at("/account/canConfirm").asBoolean()).isFalse();
        assertThat(count("finance_receipt")).isZero();
        // 接下来的线下收款场景没有有效线上支付记录。
        jdbc.update("UPDATE finance_payment_txn SET deleted=1 WHERE id=39652");
        jdbc.update("UPDATE finance_refund_txn SET deleted=1 WHERE id=39653");
        jdbc.update("UPDATE trade_order SET status='COMPLETED' WHERE id=39612");
    }

    private void verifyPendingReturn(Browser admin, String token) throws Exception {
        var path = AR + "/AR39632";
        jdbc.update("""
                INSERT INTO aftersale_request (id,aftersale_no,order_no,user_no,club_code,aftersale_type,status,reason_code)
                VALUES (39670,'SH-EX','DD39612','QA-LEDGER-USER','CLUB-QA','EXCHANGE','APPROVED','QA'),
                       (39671,'SH-RE','DD39612','QA-LEDGER-USER','CLUB-QA','RETURN_REFUND','PENDING_REVIEW','QA'),
                       (39672,'SH-CS','DD39611','QA-LEDGER-USER',NULL,'RETURN_REFUND','PENDING_REVIEW','QA')
                """);
        jdbc.update("""
                INSERT INTO aftersale_request_item(id,aftersale_no,order_item_id,sku_code,applied_qty)
                VALUES (39673,'SH-EX',1,'SKU-EX',1),(39674,'SH-RE',2,'SKU-RE',1),(39675,'SH-CS',3,'SKU-CS',1)
                """);
        var blocked = admin.read(path).path("account");
        assertThat(blocked.path("canConfirm").asBoolean()).isFalse();
        assertThat(blocked.path("confirmBlockReason").asString()).contains("退货");
        assertThat(admin.read(AR + "?keyword=AR39632").at("/items/0")).isEqualTo(blocked);
        upload(token, path, 409);
        verifyNoInteractions(storage);
        var attempt = post(token, path + "/confirm", "returning", confirmation(1, "BK-QA-001", 180), 409);
        assertThat(attempt.path("detail").asString()).contains("退货");
        assertThat(count("finance_receipt")).isZero();
        // 退货驳回后，仍有等额换货的账期单可以上传凭证、确认收款。现金单仍按真实到账自动核销。
        jdbc.update("UPDATE aftersale_request SET status='REJECTED' WHERE id=39671");
        assertThat(admin.read(path).at("/account/canConfirm").asBoolean()).isTrue();
    }

    private void verifyCash(Browser admin) throws Exception {
        var since = LocalDateTime.now(ZoneOffset.UTC).minusHours(1);
        assertThat(ledgers.pendingCash(since.plusDays(1), null, 1)).isEmpty();
        var candidates = ledgers.pendingCash(since, null, 1);
        assertThat(candidates).hasSize(1);
        var payment = candidates.getFirst();
        assertThat(payment.transactionNo()).isEqualTo("WX-QA-001");
        assertThat(ledgers.pendingCash(since, payment, 1)).isEmpty();
        assertThatThrownBy(() -> settlement.settle(payment.orderNo(), "WRONG")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> settlement.settle("DD39612", payment.transactionNo())).isInstanceOf(BizException.class);
        jdbc.update("""
                INSERT INTO finance_refund_txn(id,refund_no,payment_txn_no,order_no,channel,refund_amount,status)
                VALUES (39651,'TK39651','ZF39650','DD39611','WECHAT',180,'PENDING')
                """);
        assertThat(ledgers.pendingCash(since, null, 1)).isEmpty();
        assertThatThrownBy(() -> settlement.settle(payment.orderNo(), payment.transactionNo())).isInstanceOf(BizException.class);
        jdbc.update("UPDATE finance_refund_txn SET status='FAILED' WHERE id=39651");
        try (var executor = Executors.newFixedThreadPool(4)) {
            var gate = new CountDownLatch(1);
            var futures = IntStream.range(0, 4).mapToObj(i -> executor.submit(() -> {
                gate.await();
                return settlement.settle(payment.orderNo(), payment.transactionNo());
            })).toList();
            gate.countDown();
            int settled = 0;
            for (var future : futures) {
                if (future.get(10, TimeUnit.SECONDS)) settled++;
            }
            assertThat(settled).isOne();
        }
        assertThat(settlement.settle(payment.orderNo(), payment.transactionNo())).isFalse();
        assertThatThrownBy(() -> settlement.settle(payment.orderNo(), "WRONG")).isInstanceOf(BizException.class);
        assertThat(ledgers.pendingCash(since, null, 1)).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM finance_receipt c JOIN finance_payment_txn p ON c.bank_serial_no = p.channel_txn_no
                WHERE c.created_by IS NULL AND c.updated_by IS NULL AND c.received_at = p.paid_at AND c.amount = p.amount
                """, Long.class)).isEqualTo(1L);
        // 另一条待对账记录不能遮盖已实际核销的有效现金流水。
        jdbc.update("""
                INSERT INTO finance_payment_txn
                    (id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                VALUES (39654,'ZF39654','DD39611','WECHAT','WX-QA-003',180,'RECONCILE_NEEDED',UTC_TIMESTAMP(6),1)
                """);
        assertThat(admin.read(AR + "?keyword=AR39631").at("/items/0/transactionNo").asString())
                .isEqualTo(payment.transactionNo());
        // 现金单虽编号较小，但它的确认时间晚于另一笔待收账款的创建时间。
        var mixed = admin.read(AR + "?keyword=AR3963");
        assertThat(mixed.at("/items/0/receivableNo").asString()).isEqualTo("AR39631");
        assertThat(mixed.at("/items/1/receivableNo").asString()).isEqualTo("AR39632");
        assertThat(mixed.at("/items/1/status").asString()).isEqualTo("OPEN");
        var paid = admin.read(AR + "/AR39631");
        assertThat(paid.at("/account/transactionNo").asString()).isEqualTo(payment.transactionNo());
        assertThat(paid.at("/account/status").asString()).isEqualTo("PAID");
        assertThat(paid.at("/account/receiptNo").asString()).matches("SK[1-9][0-9]*");
        assertThat(paid.at("/account/receiptWarning").asString()).contains("另有支付记录");
        assertThatThrownBy(() -> settlement.settle(payment.orderNo(), payment.transactionNo())).isInstanceOf(BizException.class);
        assertThat(paid.at("/account/paymentTxnNo").asString()).isEqualTo("ZF39650");
        jdbc.update("UPDATE finance_payment_txn SET deleted=1 WHERE id=39650");
        try {
            var missing = admin.read(AR + "/AR39631").path("account");
            assertThat(missing.path("receiptNo").asString()).isEqualTo(paid.at("/account/receiptNo").asString());
            assertThat(missing.path("receiptWarning").asString()).isNotBlank();
            assertThat(missing.path("transactionNo").isNull() || missing.path("transactionNo").isMissingNode()).isTrue();
        } finally {
            jdbc.update("UPDATE finance_payment_txn SET deleted=0 WHERE id=39650");
        }
        assertThat(paid.at("/history/0/transactionNo").asString()).isEqualTo(payment.transactionNo());
        assertThat(paid.at("/history/0/operatorName").asString()).isEqualTo("系统自动核销");
    }

    private void pay(Browser admin, String token) throws Exception {
        var account = AP + "/AP39642";
        var confirm = account + "/confirm";
        assertThat(admin.read(AP + "?keyword=AP39642").at("/items/0/supplierName").asString()).isEqualTo("洛阳台球器材厂");
        assertThat(admin.read(AP).get("summary")).isEqualTo(admin.read(AP + "?keyword=AP39642").get("summary"));
        post(token, confirm, "too-much", confirmation(1, "BK-PAY-001", 181), 400);
        var image = upload(token, account);
        post(token, confirm, "bad-image", Map.of("version", 1, "transactionNo", "BK-PAY-001",
                "amount", 60, "fileKeys", List.of("untrusted.png")), 409);
        post(token, confirm, "first", Map.of("version", 1, "transactionNo", "BK-PAY-001",
                "amount", 60, "fileKeys", List.of(image)), 200);
        assertThat(admin.read(account).at("/account/status").asString()).isEqualTo("PARTIAL_PAID");
        assertThat(admin.read(account).at("/account/invoiceStatus").asString()).isEqualTo("NOT_APPLIED");
        transactions.executeWithoutResult(tx ->
                ledgers.markInvoicePending("AP39642", "SUP-QA", 2, staff.access("developer").id()));
        var partial = admin.read(AP + "?status=PARTIAL_PAID&invoiceStatus=PENDING").path("summary");
        assertThat(partial.path("totalAmount").asInt()).isEqualTo(180);
        assertThat(partial.path("paidAmount").asInt()).isEqualTo(60);
        assertThat(partial.path("unpaidAmount").asInt()).isEqualTo(120);
        assertThat(partial.path("pendingInvoiceCount").asInt()).isOne();
        var empty = admin.read(AP + "?status=OPEN&invoiceStatus=PENDING").path("summary");
        assertThat(empty.path("partialCount").asInt()).isOne();
        assertThat(empty.path("paidAmount").asInt()).isZero();
        assertThat(empty.path("pendingInvoiceCount").asInt()).isZero();
        export(admin, AP + "/export?status=PARTIAL_PAID&invoiceStatus=PENDING", AP_HEADERS, row -> {
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("AP39642");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("洛阳器材");
            assertThat(row.getSheet().getColumnWidth(2)).isGreaterThanOrEqualTo(44 * 256);
            amounts(row, 3, 180, 60, 120);
            assertThat(row.getCell(6).getStringCellValue()).isEqualTo("月结 30 天");
            assertThat(row.getCell(7).getCellStyle().getDataFormatString()).isEqualTo("yyyy-mm-dd");
            assertThat(row.getCell(8).getNumericCellValue()).isEqualTo(0.13);
            assertThat(row.getCell(8).getCellStyle().getDataFormatString()).isEqualTo("0%");
            assertThat(row.getCell(9).getStringCellValue()).isEqualTo("部分付款");
        });
        jdbc.update("UPDATE finance_supplier_payment SET amount=59 WHERE payable_no='AP39642'");
        post(token, confirm, "wrong-balance", confirmation(3, "BK-PAY-004", 120), 409);
        assertThat(count("finance_supplier_payment")).isOne();
        jdbc.update("UPDATE finance_supplier_payment SET amount=60 WHERE payable_no='AP39642'");
        post(token, confirm, "repeat-no", confirmation(3, "BK-PAY-001", 120), 409);
        post(token, confirm, "old-ticket", Map.of("version", 3, "transactionNo", "BK-PAY-002",
                "amount", 120, "fileKeys", List.of(image)), 409);
        var left = http.sendAsync(request(token, confirm, "left", confirmation(3, "BK-PAY-002", 120)),
                HttpResponse.BodyHandlers.ofString());
        var right = http.sendAsync(request(token, confirm, "right", confirmation(3, "BK-PAY-003", 120)),
                HttpResponse.BodyHandlers.ofString());
        assertThat(List.of(left.join().statusCode(), right.join().statusCode())).containsExactlyInAnyOrder(200, 409);
        assertThat(admin.read(account).at("/account/status").asString()).isEqualTo("PAID");
        var lastPayment = admin.read(account).at("/history/0/confirmedAt");
        assertThat(lastPayment.isString()).isTrue();
        assertThat(admin.read(AP).at("/items/0/confirmedAt")).isEqualTo(lastPayment);
        var supplement = upload(token, account);
        post(token, account + "/vouchers", "supplement", Map.of("version", 4, "fileKeys", List.of(supplement)), 200);
        var details = admin.read(account);
        assertThat(details.at("/account/paidAmount").asDouble()).isEqualTo(180);
        assertThat(details.path("history").size()).isEqualTo(3);
        var signed = details.at("/history/0/attachments/0/url").asString();
        assertThat(signed).startsWith("https://test.invalid/").isNotEqualTo(admin.read(account).at("/history/0/attachments/0/url").asString());
        assertThat(count("finance_supplier_payment")).isEqualTo(2);
        assertThat(count("finance_supplier_payment_voucher")).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT file_ref FROM finance_supplier_payment_voucher", String.class))
                .allSatisfy(ref -> assertThat(ref).contains("file_key").doesNotContain("https://"));
        jdbc.update("UPDATE supply_supplier SET tax_rate=NULL WHERE supplier_code='SUP-QA'");
        export(admin, AP + "/export?status=PAID", AP_HEADERS, row -> {
            assertThat(row.getCell(8).getNumericCellValue()).isZero();
            assertThat(row.getCell(8).getCellStyle().getDataFormatString()).isEqualTo("0%");
        });
        jdbc.update("UPDATE supply_supplier SET short_name=NULL,tax_rate='免税' WHERE supplier_code='SUP-QA'");
        export(admin, AP + "/export?status=PAID", AP_HEADERS, row -> {
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("洛阳台球器材厂");
            amounts(row, 3, 180, 180, 0);
            assertThat(row.getCell(8).getStringCellValue()).isEqualTo("免税");
            assertThat(row.getCell(9).getStringCellValue()).isEqualTo("已付款");
        });
    }

    private void export(Browser admin, String path, List<String> headers, Consumer<Row> verify) throws Exception {
        var download = admin.download(path);
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.headers().firstValue("X-Export-Count")).contains("1");
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(download.body()))) {
            var sheet = workbook.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(1);
            var header = sheet.getRow(0);
            assertThat(IntStream.range(0, header.getLastCellNum())
                    .mapToObj(i -> header.getCell(i).getStringCellValue()).toList()).containsExactlyElementsOf(headers);
            var row = sheet.getRow(1);
            assertThat((int) row.getLastCellNum()).isEqualTo(headers.size());
            assertThat(row.getCell(0).getCellType()).isEqualTo(CellType.STRING);
            verify.accept(row);
        }
    }

    private static void amounts(Row row, int start, double... expected) {
        for (int i = 0; i < expected.length; i++) {
            var cell = row.getCell(start + i);
            assertThat(cell.getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(cell.getCellStyle().getDataFormatString()).isEqualTo("#,##0.00");
            assertThat(cell.getNumericCellValue()).isEqualTo(expected[i]);
        }
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }

    private String login(String username, String password) throws Exception {
        return new Browser().write("POST", "auth/login", Map.of("username", username, "password", password), 200)
                .get("accessToken").asString();
    }

    private static Map<String, Object> confirmation(int version, String number, int amount) {
        return Map.of("version", version, "transactionNo", number, "amount", amount);
    }

    private HttpRequest request(String token, String path, String key, Object body) {
        return HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token).header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
    }

    private JsonNode post(String token, String path, String key, Object body, int expected) throws Exception {
        var result = http.send(request(token, path, key, body), HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(path + " " + result.body()).isEqualTo(expected);
        return json.readTree(result.body());
    }

    private String upload(String token, String path) throws Exception {
        return upload(token, path, 200);
    }

    private String upload(String token, String path, int expected) throws Exception {
        var png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
        var request = HttpRequest.newBuilder(uri(path + "/attachments")).header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=ledger")
                .POST(HttpRequest.BodyPublishers.concat(
                        HttpRequest.BodyPublishers.ofString("--ledger\r\nContent-Disposition: form-data; name=\"file\";"
                                + " filename=\"voucher.png\"\r\nContent-Type: image/png\r\n\r\n"),
                        HttpRequest.BodyPublishers.ofByteArray(png), HttpRequest.BodyPublishers.ofString("\r\n--ledger--\r\n")))
                .build();
        var result = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(expected);
        return expected == 200 ? json.readTree(result.body()).get("file_key").asString() : null;
    }

    private void seed() {
        jdbc.update("INSERT INTO identity_user(id,user_no,display_name) VALUES (39601,'QA-LEDGER-USER','台球馆店长')");
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,discount_amount,
                    payable_amount,status,pay_expire_at,current_price_version_no,freight_amount,created_at)
                VALUES (39611,'DD39611','PERSONAL','CASH','QA-LEDGER-USER',NULL,180,0,180,'COMPLETED',
                        UTC_TIMESTAMP(6) + INTERVAL 1 DAY,1,0,UTC_TIMESTAMP(6)-INTERVAL 3 MINUTE),
                       (39612,'DD39612','CLUB','CREDIT','QA-LEDGER-USER','CLUB-QA',180,0,180,'COMPLETED',
                        UTC_TIMESTAMP(6) + INTERVAL 1 DAY,1,0,UTC_TIMESTAMP(6)-INTERVAL 3 MINUTE)
                """);
        jdbc.update("UPDATE trade_order SET credit_term_code='NET30',credit_term_days=30 WHERE id=39612");
        jdbc.update("""
                INSERT INTO trade_order_price_version (id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (39625,'DD39611',1,'SYSTEM_QUOTE',180,1,180),
                       (39626,'DD39612',1,'SYSTEM_QUOTE',180,1,180)
                """);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,due_date)
                VALUES (39631,'AR39631','DD39611',NULL,180,NULL),
                       (39632,'AR39632','DD39612','CLUB-QA',180,(SELECT DATE(created_at + INTERVAL 8 HOUR) + INTERVAL 30 DAY
                           FROM trade_order WHERE id=39612))
                """);
        jdbc.update("""
                INSERT INTO supply_supplier(id,supplier_code,name,short_name,tax_rate,invoice_type,settlement_mode)
                VALUES (39641,'SUP-QA','洛阳台球器材厂','洛阳器材','13%','增值税专用发票','月结 30 天')
                """);
        jdbc.update("""
                INSERT INTO finance_supplier_payable(id,payable_no,supplier_code,payable_amount,due_date)
                VALUES (39642,'AP39642','SUP-QA',180,UTC_DATE() + INTERVAL 30 DAY)
                """);
    }

    /** 同一笔账款在未筛选汇总、按单号筛选、详情中必须使用同一逾期条件。 */
    private void verifyOverdueAmount(Browser admin) throws Exception {
        jdbc.update("UPDATE trade_order SET created_at=created_at-INTERVAL 35 DAY WHERE id=39612");
        jdbc.update("UPDATE contract_order_agreement SET signed_at=signed_at-INTERVAL 35 DAY,"
                + "due_date=due_date-INTERVAL 35 DAY WHERE id=39635");
        jdbc.update("UPDATE finance_receivable SET due_date=due_date-INTERVAL 35 DAY WHERE id=39632");
        for (int amount : List.of(179, 181, 180)) {
            jdbc.update("UPDATE finance_receivable SET receivable_amount=? WHERE id=39632", amount);
            boolean eligible = amount == 180;
            var account = admin.read(AR + "/AR39632").get("account");
            var filtered = admin.read(AR + "?keyword=AR39632");
            assertThat(account.get("receiptWarning").isNull()).isEqualTo(eligible);
            assertThat(account.get("overdueDays").asInt()).isEqualTo(eligible ? 5 : 0);
            assertThat(filtered.at("/items/0")).isEqualTo(account);
            assertThat(filtered.at("/summary/overdueCount").asInt()).isEqualTo(eligible ? 1 : 0);
            assertThat(admin.read(AR).at("/summary/overdueCount")).isEqualTo(filtered.at("/summary/overdueCount"));
        }
        assertThat(admin.read(AR + "?status=OPEN&size=1&page=2").at("/summary/overdueCount").asInt()).isOne();
        var paid = admin.read(AR + "?status=PAID").path("summary");
        assertThat(paid.path("overdueCount").asInt()).isZero();
        assertThat(paid.path("unpaidAmount").asInt()).isZero();
        assertThat(paid.path("openCount").asInt()).isEqualTo(2);
        assertThat(admin.read(AR + "?keyword=AR3963&status=PAID").path("summary")).isEqualTo(paid);
        // 历史部分收款保留账面余额，未匹配全额核销时不将异常账款计作逾期。
        jdbc.update("UPDATE finance_receivable SET status='PARTIAL_PAID',received_amount=60 WHERE id=39632");
        var partial = admin.read(AR + "?status=PARTIAL_PAID");
        assertThat(partial.at("/summary/unpaidAmount").asInt()).isEqualTo(120);
        assertThat(partial.at("/items/0/overdueDays").asInt()).isZero();
        assertThat(partial.at("/summary/overdueCount").asInt()).isZero();
        assertThat(admin.read(AR + "?keyword=AR3963&status=PARTIAL_PAID").path("summary"))
                .isEqualTo(partial.path("summary"));
        var open = admin.read(AR + "?status=OPEN").path("summary");
        assertThat(open.path("unpaidAmount").asInt()).isZero();
        assertThat(open.path("partialCount").asInt()).isOne();
        jdbc.update("UPDATE finance_receivable SET status='OPEN',received_amount=0 WHERE id=39632");
        jdbc.update("UPDATE trade_order SET created_at=created_at+INTERVAL 35 DAY WHERE id=39612");
        jdbc.update("UPDATE contract_order_agreement SET signed_at=signed_at+INTERVAL 35 DAY,"
                + "due_date=due_date+INTERVAL 35 DAY WHERE id=39635");
        jdbc.update("UPDATE finance_receivable SET due_date=due_date+INTERVAL 35 DAY WHERE id=39632");
    }
}
