package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceSource;
import com.rigour.mall.integration.cos.FinanceObjectStorage;
import com.rigour.mall.usecase.finance.ledger.CashPaymentRecovery;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** 真实 HTTP、MySQL 和 Redis 会话；仅替换外部私桶，核验最终取出的对象键。 */
@TestPropertySource(properties = {"mall.finance.cash.recovery.enabled=true", "mall.finance.cash.recovery.since=2020-01-01T00:00:00Z"})
class MiniInvoiceWorkflowTest extends AdminHttpTestSupport {
    private static final String BASE = "/api/mini/v1/finance/invoices";
    private final HttpClient http = HttpClient.newHttpClient();
    @Autowired StringRedisTemplate tokens;
    @Autowired FinanceInvoices invoices;
    @Autowired CashPaymentRecovery recovery;
    @Autowired TransactionTemplate transactions;
    @MockitoBean FinanceObjectStorage storage;

    @Test
    void onlyApplicantSeesOwnMergedRequestsAndCurrentUnreversedOriginal() throws Exception {
        jdbc.update("""
                INSERT INTO identity_user(id,user_no,display_name,status)
                VALUES (3920,'MINI-INV-A','门店负责人','ACTIVE'), (3921,'MINI-INV-B','同店店长','ACTIVE')
                """);
        String member = token(3920);
        String other = token(3921);
        seedOrder(3922, "MINI-INV-A");
        seedOrder(3923, "MINI-INV-A");
        seedOrder(3924, "MINI-INV-A");
        seedOrder(3925, "MINI-INV-B");
        recovery.retry();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt WHERE created_by IS NULL", Long.class)).isEqualTo(4);
        assertThat(apply(member, List.of("DD-MI3922", "DD-MI3923"), 409))
                .isEqualTo("订单尚未全部签收，请在全部商品签收后申请开票");
        seedOrder(3926, "MINI-INV-A");
        jdbc.update("UPDATE trade_order SET pay_mode='CREDIT' WHERE order_no='DD-MI3926'");
        assertThat(apply(member, List.of("DD-MI3926"), 409))
                .isEqualTo("财务尚未确认全额收款，请在收款确认后申请开票");
        jdbc.update("UPDATE trade_order SET status='COMPLETED', completed_at=UTC_TIMESTAMP(6) WHERE order_no='DD-MI3922'");
        assertThat(get(null, "", 401).path("detail").asString()).isEqualTo("请先登录小程序");
        assertThat(get(member, "?size=abc", 400).at("/errors/0/field").asString()).isEqualTo("size");
        assertThat(get(member, "?status=INVALID", 400).path("detail").asString()).isEqualTo("状态格式不正确，请核对后重试");
        get(member, "?status=NOT_APPLIED", 400);
        get(member, "?size=101", 400);
        get(member, "?page=0", 400);
        assertThat(get(member, "", 200).path("total").asInt()).isZero();

        String no = apply(member, List.of("DD-MI3922", "DD-MI3923"));
        String path = "/" + no;
        var item = get(member, "?status=PENDING", 200).at("/items/0");
        assertThat(item.path("requestNo").asString()).isEqualTo(no);
        assertThat(item.path("orderNos").size()).isEqualTo(2);
        assertThat(item.path("totalAmount").asInt()).isEqualTo(360);
        assertThat(item.toString()).doesNotContain("taxNo", "receiveEmail", "fileRef");
        var detail = get(member, path, 200);
        assertThat(detail.at("/invoice/status").asString()).isEqualTo("PENDING");
        assertThat(detail.at("/orders/1/amount").asInt()).isEqualTo(180);
        assertThat(detail.at("/history/0/eventType").asString()).isEqualTo("SUBMIT");
        assertThat(detail.path("receiveEmail").asString()).isEqualTo("finance@example.test");
        get(member, path + "/original", 404);
        get(other, path, 404);
        assertThat(get(other, "?userNo=MINI-INV-A", 200).path("total").asInt()).isZero();

        transactions.executeWithoutResult(tx -> invoices.issue(invoices.find(no), invoices.allocations(List.of(no)),
                source("old"), 3901));
        transactions.executeWithoutResult(tx -> invoices.replace(invoices.find(no), source("new"), 3901));
        String pending = apply(member, List.of("DD-MI3924"));
        String foreign = apply(other, List.of("DD-MI3925"));
        var second = get(member, "?size=1&page=2", 200);
        assertThat(second.path("total").asInt()).isEqualTo(2);
        assertThat(second.at("/items/0/requestNo").asString()).isEqualTo(no);
        assertThat(get(member, "?status=PENDING", 200).at("/items/0/requestNo").asString()).isEqualTo(pending);
        var issued = get(member, "?status=ISSUED", 200);
        assertThat(issued.path("total").asInt()).isOne();
        assertThat(issued.toString()).doesNotContain(foreign, "old", "file_key", "FP-MINI-INTERNAL");
        var current = get(member, path, 200);
        assertThat(current.at("/invoice/hasFile").asBoolean()).isTrue();
        assertThat(current.at("/invoice/invoiceNo").asString()).isEqualTo("new-number");
        assertThat(current.at("/invoice/issuedAt").isNull()).isTrue();
        assertThat(current.path("fileName").asString()).isEqualTo("new.pdf");
        assertThat(current.path("history").size()).isEqualTo(3);
        assertThat(current.toString()).doesNotContain("old", "file_key", "operator", "remark", "FP-MINI-INTERNAL");
        assertThat(get(other, path + "/original", 404).path("detail").asString()).isEqualTo("开票申请不存在或无权查看");
        get(member, "/" + foreign, 404);
        verifyNoInteractions(storage);
        doAnswer(call -> {
            call.getArgument(1, OutputStream.class).write(new byte[]{1, 2, 3});
            return null;
        }).when(storage).download(eq("invoice/new.pdf"), any());
        var downloaded = read(member, path + "/original?versionNo=1");
        assertThat(downloaded.statusCode()).isEqualTo(200);
        assertThat(downloaded.headers().firstValue("Content-Type")).contains("application/pdf");
        assertThat(downloaded.headers().firstValue("Cache-Control")).contains("private, no-store");
        assertThat(downloaded.body()).containsExactly(1, 2, 3);
        verify(storage).download(eq("invoice/new.pdf"), any());

        jdbc.update("UPDATE finance_invoice_file_version SET deleted=1 WHERE invoice_no='FP-MINI-INTERNAL' AND is_current=1");
        var missing = get(member, path, 200);
        assertThat(missing.at("/invoice/status").asString()).isEqualTo("ISSUED");
        assertThat(missing.at("/invoice/hasFile").asBoolean()).isFalse();
        get(member, path + "/original", 404);
        jdbc.update("UPDATE finance_invoice_file_version SET deleted=0 WHERE invoice_no='FP-MINI-INTERNAL' AND is_current=1");
        jdbc.update("""
                INSERT INTO finance_invoice_document(id,request_no,doc_type,invoice_no,amount,red_for_invoice_no)
                VALUES (3980,?,'RED','FP-RED-MINI',360,'FP-MINI-INTERNAL')
                """, no);
        get(member, path, 404);
        get(member, path + "/original", 404);
        assertThat(get(member, "?status=ISSUED", 200).path("total").asInt()).isZero();
        transactions.executeWithoutResult(tx -> invoices.cancel(invoices.find(pending), 3901));
        get(member, "/" + pending, 404);
        assertThat(get(member, "", 200).path("items").isEmpty()).isTrue();
        verifyNoMoreInteractions(storage);
    }

    private InvoiceSource source(String name) {
        return new InvoiceSource("FP-MINI-INTERNAL", name + "-number", null, name + ".pdf",
                json.writeValueAsString(Map.of("file_key", "invoice/" + name + ".pdf", "url", "")));
    }

    private String apply(String token, List<String> orders) throws Exception {
        return apply(token, orders, 200);
    }

    private String apply(String token, List<String> orders, int expected) throws Exception {
        var body = Map.of("orderNos", orders, "title", "台球俱乐部", "invoiceType", "VAT_NORMAL",
                "receiveEmail", "finance@example.test");
        var request = HttpRequest.newBuilder(endpoint("")).header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json").header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        var result = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(expected);
        var payload = json.readTree(result.body());
        if (expected == 200) return payload.get("requestNo").asString();
        assertThat(payload.path("code").asString()).isEqualTo("STATE_CONFLICT");
        assertThat(payload.path("status").asInt()).isEqualTo(expected);
        assertThat(payload.path("traceId").asString()).isNotBlank().isEqualTo(result.headers().firstValue("X-Trace-Id").orElseThrow());
        return payload.path("detail").asString();
    }

    private URI endpoint(String suffix) {
        return URI.create("http://127.0.0.1:" + port + BASE + suffix);
    }

    private HttpResponse<byte[]> read(String token, String suffix) throws Exception {
        var req = HttpRequest.newBuilder(endpoint(suffix)).timeout(Duration.ofSeconds(20));
        if (token != null) {
            req.header("Authorization", "Bearer " + token);
        }
        return http.send(req.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private JsonNode get(String token, String suffix, int status) throws Exception {
        var response = read(token, suffix);
        assertThat(response.statusCode()).as(suffix).isEqualTo(status);
        var payload = json.readTree(response.body());
        if (status >= 400) {
            assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("application/problem+json");
            assertThat(payload.path("detail").asString()).isNotBlank();
            assertThat(payload.path("code").asString()).isNotBlank();
            assertThat(payload.path("traceId").asString()).isEqualTo(response.headers().firstValue("X-Trace-Id").orElseThrow());
        }
        return payload;
    }

    private String token(long userId) {
        byte[] opaque = new byte[32];
        new SecureRandom().nextBytes(opaque);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(opaque);
        tokens.opsForValue().set("rigour:mall:auth:mini:token:" + token, userId + "|1", Duration.ofMinutes(10));
        return token;
    }

    private void seedOrder(int id, String userNo) {
        String order = "DD-MI" + id;
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,discount_amount,
                    payable_amount,status,paid_at,pay_expire_at,current_price_version_no,freight_amount,created_at)
                VALUES (?,?,'CLUB','CASH',?,'CL-INV',180,0,180,?,UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE,UTC_TIMESTAMP(6)+INTERVAL 1 HOUR,1,0,
                    UTC_TIMESTAMP(6)-INTERVAL 3 MINUTE)
                """, id, order, userNo, id == 3922 ? "TO_SHIP" : "COMPLETED");
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (?,?,1,'SYSTEM_QUOTE',180,1,180)
                """, id, order);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,received_amount,status)
                VALUES (?,?,?,'CL-INV',180,0,'OPEN')
                """, id, "AR-MI" + id, order);
        jdbc.update("""
                INSERT INTO finance_payment_txn
                    (id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                VALUES (?,?,?,'WECHAT',?,180,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 2 MINUTE,1)
                """, id, "TX-MI" + id, order, "WX-MI" + id);
    }
}
