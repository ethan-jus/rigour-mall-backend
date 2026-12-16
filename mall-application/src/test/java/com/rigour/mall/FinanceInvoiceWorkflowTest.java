package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.integration.cos.FinanceObjectStorage;
import com.rigour.mall.usecase.finance.InvoiceCommands;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** 容器 MySQL、Redis 和真实管理端 HTTP。外部私桶在本地测试用替身。 */
class FinanceInvoiceWorkflowTest extends AdminHttpTestSupport {
    private static final String BASE = "finance/invoices";
    private static final InvoiceProfile PROFILE = new InvoiceProfile("台球俱乐部", null, null, "VAT_NORMAL", null);
    private final HttpClient http = HttpClient.newHttpClient();
    @Autowired InvoiceCommands commands;
    @MockitoBean FinanceObjectStorage storage;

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
        assertThatThrownBy(() -> apply("early")).isInstanceOf(BizException.class);
        collect();
        var no = apply("accepted");
        assertThat(apply("accepted")).isEqualTo(no);
        assertThatThrownBy(() -> apply("again")).isInstanceOf(BizException.class);
        String path = BASE + "/" + no;
        assertThat(admin.read(BASE + "?status=PENDING&keyword=" + no).at("/stats/orderCount").asInt()).isEqualTo(1);
        assertThat(admin.read(path).at("/orderNos/0").asString()).isEqualTo("DD-INV-QA");
        var edit = Map.of("version", 1, "title", "球台门店", "invoiceType", "VAT_NORMAL", "taxRate", "13%");
        send(token, path, "PUT", edit, 200);
        send(token, path, "PUT", edit, 409);
        when(storage.upload(anyString(), anyString(), anyString(), anyLong(), any()))
                .thenReturn("local/invoice/a.png", "local/invoice/b.png");
        when(storage.sign(anyString())).thenAnswer(call -> "https://test.invalid/" + UUID.randomUUID());
        upload(token, path + "/issue", 2);
        assertThat(admin.read(BASE + "?status=PENDING").get("total").asInt()).isZero();
        assertThat(admin.read(BASE + "?status=ISSUED").at("/items/0/hasFile").asBoolean()).isTrue();
        assertThat(admin.read(path).at("/files/0/url").asString()).isNotEqualTo(admin.read(path).at("/files/0/url").asString());
        upload(token, path + "/file", 3);
        var history = admin.read(path).get("files");
        assertThat(history.size()).isEqualTo(2);
        assertThat(history.get(0).get("current").asBoolean()).isTrue();
        assertThat(history.get(1).get("current").asBoolean()).isFalse();
        send(token, path + "?version=4", "DELETE", null, 409);
        assertThat(admin.download(BASE + "/export?status=ISSUED").statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_invoice_document_order WHERE order_no='DD-INV-QA'",
                Integer.class)).isOne();
        jdbc.update("INSERT INTO supply_supplier(id,supplier_code,name,tax_rate,invoice_type) VALUES (3791,'SUP-INV','专业台球器材','13%','增值税普通发票')");
        jdbc.update("INSERT INTO finance_supplier_payable(id,payable_no,supplier_code,payable_amount) VALUES (3792,'AP-INV','SUP-INV',180)");
        upload(token, BASE + "/supplier/AP-INV", 1);
        assertThat(admin.read(BASE + "?status=ISSUED&businessType=SUPPLIER_PAYABLE").at("/items/0/payableNo").asString())
                .isEqualTo("AP-INV");
    }

    private String apply(String key) {
        return commands.apply(3790, key, List.of("DD-INV-QA"), PROFILE).requestNo();
    }

    private void send(String token, String path, String method, Object body, int status) throws Exception {
        var req = HttpRequest.newBuilder(uri(path)).header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", UUID.randomUUID().toString()).header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        var result = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(status);
    }

    private void upload(String token, String path, int version) throws Exception {
        var png = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aA5kAAAAASUVORK5CYII=");
        var req = HttpRequest.newBuilder(uri(path + "?version=" + version)).header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", UUID.randomUUID().toString()).header("Content-Type", "multipart/form-data; boundary=invoice")
                .POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(
                        "--invoice\r\nContent-Disposition: form-data; name=\"file\"; filename=\"invoice.png\"\r\nContent-Type: image/png\r\n\r\n"),
                        HttpRequest.BodyPublishers.ofByteArray(png), HttpRequest.BodyPublishers.ofString("\r\n--invoice--\r\n"))).build();
        var result = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
    }

    private void seed() {
        jdbc.update("INSERT INTO identity_user(id,user_no,display_name,status) VALUES (3790,'INV-USER','俱乐部负责人','ACTIVE')");
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,
                    payable_amount,status,pay_expire_at,current_price_version_no,freight_amount)
                VALUES (3793,'DD-INV-QA','PERSONAL','CASH','INV-USER',180,0,180,'COMPLETED',UTC_TIMESTAMP(6),1,0)
                """);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (3794,'DD-INV-QA',1,'SYSTEM_QUOTE',180,1,180)
                """);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,receivable_amount,received_amount,status)
                VALUES (3795,'AR-INV','DD-INV-QA',180,180,'PAID')
                """);
    }

    private void collect() {
        jdbc.update("""
                INSERT INTO finance_receipt(id,receipt_no,pay_channel,bank_serial_no,amount,unallocated_amount,status,received_at)
                VALUES (3796,'SK-INV','WECHAT','WX-INV',180,0,'CONFIRMED',UTC_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO finance_receipt_allocation(id,receipt_no,receivable_no,allocated_amount,alloc_type)
                VALUES (3797,'SK-INV','AR-INV',180,'ALLOCATE')
                """);
    }
}
