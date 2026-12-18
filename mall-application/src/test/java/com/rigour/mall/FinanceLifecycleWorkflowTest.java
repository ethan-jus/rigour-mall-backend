package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.integration.cos.FinanceObjectStorage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

/** 隔离容器中的业务单据由真实 HTTP 接口办理。只替换私桶，按版本回读上传的原始字节。 */
class FinanceLifecycleWorkflowTest extends AdminHttpTestSupport {
    private static final String AR = "finance/receivables/";
    private static final String AP = "finance/payables/";
    private static final String INVOICE = "finance/invoices";
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private static final byte[] ORIGINAL = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aA5kAAAAASUVORK5CYII=");
    private static final byte[] REPLACEMENT = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
    private final HttpClient http = HttpClient.newHttpClient();
    private final Browser admin = new Browser();
    @Autowired IdGenerator ids;
    @Autowired StringRedisTemplate redis;
    @MockitoBean FinanceObjectStorage storage;
    private String operator;
    private String reader;
    private String buyer;
    private long buyerId;
    private String club;

    @BeforeEach
    void prepare() throws Exception {
        admin.login("developer", BOOTSTRAP, 200);
        operator = login("developer", BOOTSTRAP);
        buyerId = ids.nextId();
        buyer = "HY" + buyerId;
        club = "JLB" + ids.nextId();
        jdbc.update("INSERT INTO identity_user(id,user_no,display_name,status) VALUES (?,?,?,'ACTIVE')",
                buyerId, buyer, "联调申请人");
        // 仅有四页菜单，不授予确认、开票、替换、导出或原件预览。
        reader = employee(List.of(grant("receivables", "ALL"), grant("payables", "ALL"),
                grant("invoicePending", "ALL"), grant("invoiceDone", "ALL")));
    }

    private String employee(List<Map<String, String>> grants) throws Exception {
        String role = "FIN" + ids.nextId();
        String name = "fin" + ids.nextId();
        admin.write("POST", "system/roles", Map.of("code", role, "name", "联调权限" + role,
                "enabled", true, "grants", grants), 201);
        admin.write("POST", "system/accounts", account(name, 1L, role), 201);
        return login(name, EMPLOYEE_PASSWORD);
    }

    @Test
    void releasedCreditCanBeCollectedBeforeShippingAndAfterDueDate() throws Exception {
        var early = credit("TO_SHIP", 15, "OPEN", 0, 120);
        var late = credit("COMPLETED", -7, "OPEN", 0, 135);
        var closed = credit("COMPLETED", -7, "CLOSED", 0, 125);
        var partial = credit("COMPLETED", 7, "PARTIAL_PAID", 20, 130);
        var unpaid = admin.read(AR + early.no()).path("account");
        assertThat(unpaid.path("canConfirm").asBoolean()).isTrue();
        assertThat(unpaid.path("overdueDays").asInt()).isZero();
        var overdue = admin.read("finance/receivables?status=OPEN&keyword=" + late.no());
        assertThat(overdue.at("/summary/overdueCount").asInt()).isOne();
        assertThat(overdue.at("/items/0/overdueDays").asInt()).isEqualTo(7);
        assertThat(overdue.at("/items/0/canConfirm").asBoolean()).isTrue();
        var disabled = admin.read("finance/receivables?status=CLOSED&keyword=" + closed.no());
        assertThat(disabled.at("/summary/unpaidAmount").asInt()).isZero();
        assertThat(disabled.at("/summary/overdueCount").asInt()).isZero();
        assertThat(disabled.at("/items/0/confirmBlockReason").asString()).contains("关闭");
        assertThat(admin.read(AR + partial.no()).at("/account/confirmBlockReason").asString()).contains("已有收款记录");
        for (var blocked : List.of(closed, partial)) {
            post(operator, AR + blocked.no() + "/confirm", blocked.no(), confirmation(blocked.amount()), 409);
        }
        var batch = Map.of("items", List.of(batchItem(early), batchItem(closed)));
        post(reader, AR + "batch-confirm", "read", batch, 403);
        post(operator, AR + "batch-confirm", "ineligible", batch, 409);
        assertThat(admin.read(AR + early.no()).path("history").isEmpty()).isTrue();
        var path = AR + early.no() + "/confirm";
        post(operator, path, "short", confirmation(119), 400);
        var payment = confirmation(early.amount());
        post(operator, path, "early", payment, 200);
        post(operator, path, "early", payment, 200);
        post(operator, path, "early", confirmation(early.amount()), 409);
        post(operator, path, "another", payment, 409);
        var paid = admin.read(AR + early.no());
        assertThat(paid.at("/account/status").asString()).isEqualTo("PAID");
        assertThat(paid.at("/account/dueDate")).isEqualTo(unpaid.path("dueDate"));
        assertThat(paid.at("/account/confirmBlockReason").asString()).contains("结清");
        assertThat(paid.path("history").size()).isOne();
        assertThat(jdbc.queryForObject("SELECT status FROM trade_order WHERE order_no=?", String.class, early.order()))
                .isEqualTo("TO_SHIP");
        post(operator, AR + late.no() + "/confirm", "late", confirmation(late.amount()), 200);
        var cleared = admin.read("finance/receivables?status=PAID&keyword=" + late.no());
        assertThat(cleared.at("/summary/overdueCount").asInt()).isZero();
        assertThat(cleared.at("/items/0/paidAmount").asInt()).isEqualTo(late.amount());
    }

    @Test
    void collectionPermissionsAreIndependentAndMismatchedIncomingPaymentsStayUnclaimed() throws Exception {
        String single = employee(List.of(grant("receivables", "ALL"), grant("receivables.confirm", "ALL")));
        String batch = employee(List.of(grant("receivables", "ALL"), grant("receivables.batchConfirm", "ALL")));
        var normal = credit("COMPLETED", 12, "OPEN", 0, 120);
        var mismatch = credit("COMPLETED", 12, "OPEN", 0, 120);
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                VALUES (?,?,?,'BANK_TRANSFER',?,119,'SUCCEEDED',UTC_TIMESTAMP(6),1)
                """, ids.nextId(), "ZF" + ids.nextId(), mismatch.order(), "BANK" + ids.nextId());
        String path = AR + normal.no() + "/confirm";
        String bulk = AR + "batch-confirm";
        var items = Map.of("items", List.of(batchItem(normal)));
        post(single, bulk, "denied", items, 403);
        post(batch, path, "denied", confirmation(120), 403);
        assertThat(admin.read(AR + mismatch.no()).at("/account/confirmBlockReason").asString()).contains("金额");
        post(single, AR + mismatch.no() + "/confirm", "mismatch", confirmation(120), 409);
        post(batch, bulk, "bad", Map.of("items", List.of(batchItem(normal), batchItem(mismatch))), 409);
        assertThat(admin.read(AR + normal.no()).path("history").isEmpty()).isTrue();
        post(batch, bulk, "clean", items, 200);
        assertThat(admin.read(AR + normal.no()).at("/account/status").asString()).isEqualTo("PAID");
        assertThat(admin.read(AR + mismatch.no()).path("history").isEmpty()).isTrue();
    }

    @Test
    void payingAnOpenSupplierBillDoesNotRegisterAnInputInvoice() throws Exception {
        String supplier = "GYS" + ids.nextId();
        String no = "AP" + ids.nextId();
        jdbc.update("INSERT INTO supply_supplier(id,supplier_code,name,tax_rate,invoice_type) VALUES (?,?,?,'9%','VAT_SPECIAL')",
                ids.nextId(), supplier, "测试供应商");
        jdbc.update("INSERT INTO finance_supplier_payable(id,payable_no,supplier_code,payable_amount) VALUES (?,?,?,300)",
                ids.nextId(), no, supplier);
        String path = AP + no;
        var open = admin.read(path).path("account");
        assertThat(open.path("canConfirm").asBoolean()).isTrue();
        assertThat(open.path("canSupplement").asBoolean()).isFalse();
        var amount = confirmation(300);
        post(reader, path + "/confirm", no, amount, 403);
        post(operator, path + "/confirm", no, amount, 200);
        post(operator, path + "/confirm", no, amount, 200);
        post(operator, path + "/confirm", "again", amount, 409);
        var paid = admin.read(path);
        assertThat(paid.path("history").size()).isOne();
        assertThat(paid.at("/account/canConfirm").asBoolean()).isFalse();
        assertThat(paid.at("/account/canSupplement").asBoolean()).isTrue();
        assertThat(paid.at("/account/unpaidAmount").asInt()).isZero();
        String missing = "finance/payables?keyword=" + no + "&status=PAID&invoiceStatus=PENDING";
        assertThat(admin.read(missing).at("/items/0/payableNo").asString()).isEqualTo(no);
        assertThat(admin.read(INVOICE + "?status=PENDING&keyword=" + no).path("total").asInt()).isZero();
        privateFiles();
        String upload = INVOICE + "/supplier/" + no + "?version=2";
        file(reader, upload, no, ORIGINAL, 403);
        file(operator, upload, no, ORIGINAL, 200);
        assertThat(admin.read(missing).path("total").asInt()).isZero();
        var registered = admin.read(path);
        assertThat(registered.at("/account/invoiceStatus").asString()).isEqualTo("ISSUED");
        assertThat(registered.at("/account/paidAmount").asInt()).isEqualTo(300);
        assertThat(registered.path("history").size()).isOne();
        var face = admin.read(INVOICE + "/" + no);
        assertThat(face.path("invoiceType").asString()).isEqualTo("VAT_SPECIAL");
        assertThat(face.path("taxRate").asString()).isEqualTo("9%");
    }

    @Test
    void cancellingReleasesBothOrdersAndIssueRechecksAfterSales() throws Exception {
        privateFiles();
        var first = credit("COMPLETED", 15, "OPEN", 0, 120);
        var second = credit("COMPLETED", 30, "OPEN", 0, 135);
        var third = credit("COMPLETED", 7, "OPEN", 0, 150);
        var other = credit("COMPLETED", 7, "OPEN", 0, 100);
        String anotherClub = "JLB" + ids.nextId();
        jdbc.update("UPDATE trade_order SET club_code=? WHERE order_no=?", anotherClub, other.order());
        jdbc.update("UPDATE finance_receivable SET club_code=? WHERE receivable_no=?", anotherClub, other.no());
        post(operator, AR + "batch-confirm", "collect", Map.of("items",
                List.of(batchItem(first), batchItem(second), batchItem(third), batchItem(other))), 200);
        var member = memberToken();
        var orders = List.of(first.order(), second.order());
        apply(member, "duplicate", List.of(first.order(), first.order()), 400);
        apply(member, "cross-club", List.of(first.order(), other.order()), 409);
        String original = apply(member, "merged", orders, 200);
        assertThat(original).matches("KP[1-9][0-9]+");
        assertThat(apply(member, "merged", orders, 200)).isEqualTo(original);
        apply(member, "used", List.of(first.order()), 409);
        String path = INVOICE + "/" + original;
        assertThat(admin.read(path).path("totalAmount").asInt()).isEqualTo(255);
        String cancel = path + "?version=1";
        write(reader, cancel, "DELETE", "cancel", null, 403);
        write(operator, cancel, "DELETE", "cancel", null, 200);
        write(operator, cancel, "DELETE", "cancel", null, 200);
        assertThat(admin.get(path).statusCode()).isEqualTo(404);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM finance_invoice_request_event WHERE request_no=? AND event_type='CANCEL'
                """, Long.class, original)).isOne();
        String merged = apply(member, "retry", orders, 200);
        assertThat(merged).isNotEqualTo(original);
        String pending = INVOICE + "/" + merged;
        var missing = Map.of("version", 1, "title", "俱乐部开票", "invoiceType", "VAT_SPECIAL");
        var special = Map.of("version", 1, "title", "俱乐部开票", "invoiceType", "VAT_SPECIAL",
                "taxNo", "009912345678901234", "taxRate", "6%");
        write(reader, pending, "PUT", "edit", special, 403);
        assertThat(write(operator, pending, "PUT", "invalid", missing, 400).at("/errors/0/field").asString())
                .isEqualTo("taxNo");
        write(operator, pending, "PUT", "edit", special, 200);
        write(operator, pending, "PUT", "edit", special, 200);
        write(operator, pending + "?version=1", "DELETE", "stale", null, 409);
        var revised = admin.read(pending);
        assertThat(revised.path("version").asInt()).isEqualTo(2);
        assertThat(revised.path("taxRate").asString()).isEqualTo("6%");
        assertThat(revised.path("invoiceType").asString()).isEqualTo("VAT_SPECIAL");
        // 申请后发生的是换货，不影响收款，但开票登记仍需暂停，不能先为另一笔订单开票。
        long afterSaleId = ids.nextId();
        jdbc.update("""
                INSERT INTO aftersale_request(id,aftersale_no,order_no,user_no,club_code,aftersale_type,status,reason_code)
                VALUES (?,?,?,?,?,'EXCHANGE','PENDING_REVIEW','QA')
                """, afterSaleId, "SH" + afterSaleId, second.order(), buyer, club);
        String issue = pending + "/issue?version=2&invoiceNo=001234567890";
        file(reader, issue, "denied", ORIGINAL, 403);
        assertThat(file(operator, issue, "blocked", ORIGINAL, 409).path("detail").asString()).contains("售后");
        assertThat(admin.read(pending).path("status").asString()).isEqualTo("PENDING");
        jdbc.update("UPDATE aftersale_request SET status='REJECTED' WHERE id=?", afterSaleId);
        file(operator, issue, "issue", ORIGINAL, 200);
        file(operator, issue, "issue", ORIGINAL, 200);
        assertThat(jdbc.queryForList("""
                SELECT a.allocated_amount FROM finance_invoice_document_order a
                JOIN finance_invoice_document d ON d.invoice_no=a.invoice_no
                WHERE d.request_no=? ORDER BY a.allocated_amount
                """, Integer.class, merged)).containsExactly(120, 135);
        var normal = apply(member, "single", List.of(third.order()), 200);
        file(operator, INVOICE + "/" + normal + "/issue?version=1", "normal", ORIGINAL, 200);
        verifyIssued(pending, normal);
        verifyVersions(pending);
    }

    private void verifyIssued(String pending, String normal) throws Exception {
        String scope = "?status=ISSUED&businessType=MERCHANT_ORDER";
        var issued = admin.read(INVOICE + scope);
        assertThat(issued.path("total").asInt()).isEqualTo(2);
        assertThat(issued.at("/stats/totalAmount").asInt()).isEqualTo(405);
        assertThat(issued.at("/stats/taxRates").size()).isEqualTo(2);
        var vat = admin.read(INVOICE + scope + "&invoiceType=VAT_SPECIAL");
        assertThat(vat.at("/items/0/orderNos").size()).isEqualTo(2);
        assertThat(vat.at("/stats/taxRates/0/taxRate").asString()).isEqualTo("6%");
        var ordinary = admin.read(INVOICE + scope + "&invoiceType=VAT_NORMAL");
        assertThat(ordinary.at("/items/0/requestNo").asString()).isEqualTo(normal);
        assertThat(ordinary.at("/items/0/taxRate").isNull()).isTrue();
        assertThat(ordinary.at("/stats/taxRates/0/taxRate").asString()).isEqualTo("0%");
        var export = admin.download(INVOICE + "/export" + scope);
        assertThat(export.statusCode()).isEqualTo(200);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(export.body()))) {
            var sheet = book.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(2);
            for (int index = 1; index <= 2; index++) {
                var row = sheet.getRow(index);
                boolean isNormal = normal.equals(row.getCell(0).getStringCellValue());
                assertThat(row.getCell(6).getNumericCellValue()).isEqualTo(isNormal ? 150 : 255);
                assertThat(row.getCell(8).getNumericCellValue()).isEqualTo(isNormal ? 0 : 0.06);
                assertThat(row.getCell(9).getStringCellValue()).isEqualTo(isNormal ? "-" : "001234567890");
            }
        }
        assertThat(admin.read(pending).path("files").size()).isOne();
    }

    private void verifyVersions(String path) throws Exception {
        String replace = path + "/file?version=3&invoiceNo=001234567891";
        file(reader, replace, "replace", REPLACEMENT, 403);
        file(operator, replace, "replace", REPLACEMENT, 200);
        file(operator, replace, "replace", REPLACEMENT, 200);
        file(operator, replace, "old-version", ORIGINAL, 409);
        var files = admin.read(path).path("files");
        assertThat(files.size()).isEqualTo(2);
        assertThat(files.at("/0/current").asBoolean()).isTrue();
        assertThat(files.at("/1/current").asBoolean()).isFalse();
        assertThat(files.at("/1/invoiceNo").asString()).isEqualTo("001234567890");
        assertThat(files.at("/0/invoiceNo").asString()).isEqualTo("001234567891");
        assertThat(write(reader, path, "GET", "read", null, 200).path("files").isEmpty()).isTrue();
        write(reader, path + "/files/1", "GET", "preview", null, 403);
        assertThat(admin.download(path + "/files/1").body()).containsExactly(ORIGINAL);
        assertThat(admin.download(path + "/files/2").body()).containsExactly(REPLACEMENT);
        assertThat(admin.get(path + "/files/3").statusCode()).isEqualTo(404);
    }

    private record Bill(String order, String no, int amount) {}

    private Bill credit(String state, int dueIn, String status, int received, int amount) {
        long orderId = ids.nextId();
        var no = "DD" + orderId;
        long receivableId = ids.nextId();
        var ar = "AR" + receivableId;
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,
                    discount_amount,payable_amount,status,pay_expire_at,current_price_version_no,freight_amount)
                VALUES (?,?,'CLUB','CREDIT',?,?,?,0,?,?,UTC_TIMESTAMP(6),1,0)
                """, orderId, no, buyer, club, amount, amount, state);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (?,?,1,'SYSTEM_QUOTE',?,1,?)
                """, ids.nextId(), no, amount, amount);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,received_amount,status,due_date)
                VALUES (?,?,?,?,?,?,?,?)
                """, receivableId, ar, no, club, amount, received, status, LocalDate.now(BEIJING).plusDays(dueIn));
        return new Bill(no, ar, amount);
    }

    private Map<String, Object> confirmation(int amount) {
        return Map.of("version", 1, "amount", amount, "transactionNo", "BANK" + ids.nextId());
    }

    private Map<String, Object> batchItem(Bill bill) {
        return Map.of("receivableNo", bill.no(), "version", 1, "amount", bill.amount(), "transactionNo", "BANK" + ids.nextId());
    }

    private String login(String user, String password) throws Exception {
        return new Browser().write("POST", "auth/login", Map.of("username", user, "password", password), 200)
                .get("accessToken").asString();
    }

    private String memberToken() {
        var bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        var token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redis.opsForValue().set("rigour:mall:auth:mini:token:" + token, buyerId + "|1", Duration.ofMinutes(5));
        return token;
    }

    private String apply(String member, String key, List<String> orders, int expected) throws Exception {
        var data = Map.of("title", "俱乐部开票", "invoiceType", "VAT_NORMAL", "orderNos", orders);
        var target = uri("").resolve("/api/mini/v1/finance/invoices");
        return send(target, member, "POST", key, "application/json", jsonBody(data), expected)
                .path("requestNo").asString("");
    }

    private JsonNode post(String token, String path, String key, Object body, int status) throws Exception {
        return write(token, path, "POST", key, body, status);
    }

    private JsonNode write(String token, String path, String method, String key, Object body, int status) throws Exception {
        return send(uri(path), token, method, key, "application/json", jsonBody(body), status);
    }

    private HttpRequest.BodyPublisher jsonBody(Object body) {
        return body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
    }

    private JsonNode file(String token, String path, String key, byte[] bytes, int expected) throws Exception {
        var body = HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(
                        "--invoice\r\nContent-Disposition: form-data; name=\"file\"; filename=\"invoice.png\"\r\nContent-Type: image/png\r\n\r\n"),
                HttpRequest.BodyPublishers.ofByteArray(bytes), HttpRequest.BodyPublishers.ofString("\r\n--invoice--\r\n"));
        return send(uri(path), token, "POST", key, "multipart/form-data; boundary=invoice", body, expected);
    }

    private JsonNode send(URI target, String token, String method, String key, String type,
                          HttpRequest.BodyPublisher body, int expected) throws Exception {
        var request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer " + token).header("Content-Type", type)
                .header("Idempotency-Key", key).method(method, body).build();
        var result = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as("%s %s %s", method, target.getPath(), result.body()).isEqualTo(expected);
        return json.readTree(result.body());
    }

    private void privateFiles() {
        var objects = new ConcurrentHashMap<String, byte[]>();
        when(storage.upload(anyString(), anyString(), anyString(), anyLong(), any())).thenAnswer(call -> {
            String key = "local/invoice/" + UUID.randomUUID() + ".png";
            objects.put(key, call.getArgument(4, InputStream.class).readAllBytes());
            return key;
        });
        when(storage.sign(anyString())).thenAnswer(call -> "https://test.invalid/" + call.getArgument(0, String.class));
        doAnswer(call -> {
            call.getArgument(1, OutputStream.class).write(objects.get(call.getArgument(0, String.class)));
            return null;
        }).when(storage).download(anyString(), any());
    }
}
