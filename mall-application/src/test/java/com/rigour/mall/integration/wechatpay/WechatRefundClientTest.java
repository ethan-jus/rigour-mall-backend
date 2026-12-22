package com.rigour.mall.integration.wechatpay;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class WechatRefundClientTest {
    private static final String SERIAL = "PUB_KEY_ID_TEST";
    private static final String NOTIFY = "https://mall.example.com/api/callback/v1/wechatpay/payments";
    private static final String REFUND_NOTIFY = "https://mall.example.com/api/callback/v1/wechatpay/refunds";
    private static final Instant NOW = Instant.parse("2026-12-22T03:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static KeyPair merchant;
    private static KeyPair platform;
    private static String merchantPrivateKey;
    private static String platformPublicKey;

    private HttpServer server;
    private String baseUrl;
    private final ObjectMapper json = new ObjectMapper();
    private final Queue<Stub> submitResponses = new ConcurrentLinkedQueue<>();
    private final Queue<Stub> queryResponses = new ConcurrentLinkedQueue<>();
    private final AtomicReference<String> lastMethod = new AtomicReference<>();
    private final AtomicReference<String> lastPath = new AtomicReference<>();
    private final AtomicReference<String> lastAuthorization = new AtomicReference<>();
    private final AtomicReference<String> lastBody = new AtomicReference<>();

    record Stub(int status, String body, boolean signed, String serial) {
        static Stub signed(int status, String body) {
            return new Stub(status, body, true, SERIAL);
        }
    }

    @BeforeAll
    static void keys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        merchant = generator.generateKeyPair();
        platform = generator.generateKeyPair();
        merchantPrivateKey = pem("PRIVATE KEY", merchant.getPrivate().getEncoded());
        platformPublicKey = pem("PUBLIC KEY", platform.getPublic().getEncoded());
    }

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v3/refund/domestic/refunds", exchange -> {
            capture(exchange);
            String path = exchange.getRequestURI().getPath();
            boolean submit = "/v3/refund/domestic/refunds".equals(path);
            respond(exchange, submit ? submitResponses.poll() : queryResponses.poll());
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void submitBuildsSignedRefundRequest() throws Exception {
        submitResponses.add(Stub.signed(200, VALID_REFUND.replace("SUCCESS", "PROCESSING")));

        var result = client().refund(new WechatPayClient.RefundOrder("ZF123", "TK123", 5000, 12345));

        assertThat(result.refundId()).isEqualTo("5000001");
        assertThat(result.transactionId()).isEqualTo("4200001");
        assertThat(result.status()).isEqualTo("PROCESSING");
        assertThat(lastMethod.get()).isEqualTo("POST");
        assertThat(lastPath.get()).isEqualTo("/v3/refund/domestic/refunds");
        JsonNode body = json.readTree(lastBody.get());
        assertThat(body.get("out_trade_no").asString()).isEqualTo("ZF123");
        assertThat(body.get("out_refund_no").asString()).isEqualTo("TK123");
        assertThat(body.get("notify_url").asString()).isEqualTo(REFUND_NOTIFY);
        assertThat(body.get("amount").get("refund").asLong()).isEqualTo(5000L);
        assertThat(body.get("amount").get("total").asLong()).isEqualTo(12345L);
        assertThat(body.get("amount").get("currency").asString()).isEqualTo("CNY");
        String auth = lastAuthorization.get();
        assertThat(auth).startsWith("WECHATPAY2-SHA256-RSA2048 ");
        String timestamp = header(auth, "timestamp");
        String nonce = header(auth, "nonce_str");
        String signature = header(auth, "signature");
        String message = "POST\n/v3/refund/domestic/refunds\n" + timestamp + "\n" + nonce + "\n" + lastBody.get() + "\n";
        assertThat(verify(merchant.getPublic(), message, signature)).isTrue();
    }

    private static final String VALID_REFUND = """
            {"refund_id":"5000001","out_refund_no":"TK123","out_trade_no":"ZF123","status":"SUCCESS",
            "transaction_id":"4200001",
            "success_time":"2026-12-22T11:05:00+08:00","amount":{"total":12345,"refund":5000,"currency":"CNY"}}
            """.strip();

    @Test
    void refusesIncompleteOrInvalidRefundEvidence() throws Exception {
        var client = client();
        for (String bad : java.util.List.of(
                VALID_REFUND.replace("transaction_id", "absent"), VALID_REFUND.replace("4200001", " "),
                VALID_REFUND.replace("refund_id", "absent"), VALID_REFUND.replace("status", "absent"),
                VALID_REFUND.replace("TK123", "TK124"), VALID_REFUND.replace("out_refund_no", "absent"),
                VALID_REFUND.replace("out_trade_no", "absent"), VALID_REFUND.replace("amount", "absent"),
                VALID_REFUND.replace("CNY", "USD"), VALID_REFUND.replace("currency", "absent"),
                VALID_REFUND.replace("12345", "12345.9"), VALID_REFUND.replace("12345", "9223372036854775808"),
                VALID_REFUND.replace(":5000", ":0"), VALID_REFUND.replace(":5000", ":12346"),
                VALID_REFUND.replace(":5000", ":4999.9"))) {
            submitResponses.add(Stub.signed(200, bad));
            assertUnknown(() -> client.refund(new WechatPayClient.RefundOrder("ZF123", "TK123", 5000, 12345)),
                    "INVALID_RESPONSE");
            queryResponses.add(Stub.signed(200, bad));
            assertUnknown(() -> client.queryRefund("TK123"), "INVALID_RESPONSE");
        }
    }

    @Test
    void submitRejectsSignedReceiptsForOtherPaymentsOrAmounts() throws Exception {
        var client = client();
        var request = new WechatPayClient.RefundOrder("ZF123", "TK123", 5000, 12345);
        for (String bad : java.util.List.of(VALID_REFUND.replace("ZF123", "ZF124"),
                VALID_REFUND.replace("12345", "12346"), VALID_REFUND.replace(":5000", ":4999"))) {
            submitResponses.add(Stub.signed(200, bad));
            assertUnknown(() -> client.refund(request), "INVALID_RESPONSE");
        }
    }

    @Test
    void queryMapsSuccessNotExistsAndFailuresToUnknown() throws Exception {
        var client = client();
        queryResponses.add(Stub.signed(200, VALID_REFUND));

        var success = client.queryRefund("TK123");
        assertThat(lastMethod.get()).isEqualTo("GET");
        assertThat(lastPath.get()).isEqualTo("/v3/refund/domestic/refunds/TK123");
        assertThat(success.evidence()).isEqualTo(new WechatPayClient.RefundOrder("ZF123", "TK123", 5000, 12345));
        assertThat(success.status()).isEqualTo("SUCCESS");
        assertThat(success.refundId()).isEqualTo("5000001");
        assertThat(success.successTime()).isEqualTo(Instant.parse("2026-12-22T03:05:00Z"));

        queryResponses.add(Stub.signed(404, "{\"code\":\"RESOURCE_NOT_EXISTS\",\"message\":\"退款单不存在\"}"));
        assertThat(client.queryRefund("TK123").status()).isEqualTo("NOT_EXIST");

        queryResponses.add(Stub.signed(404, "{\"code\":\"NOT_FOUND\",\"message\":\"路由不存在\"}"));
        assertUnknown(() -> client.queryRefund("TK123"), "NOT_FOUND");

        queryResponses.add(Stub.signed(401, "{\"code\":\"SIGN_ERROR\",\"message\":\"签名错误\"}"));
        assertUnknown(() -> client.queryRefund("TK123"), "SIGN_ERROR");

        queryResponses.add(Stub.signed(403, "{\"code\":\"NO_AUTH\",\"message\":\"无权限\"}"));
        assertUnknown(() -> client.queryRefund("TK123"), "NO_AUTH");

        queryResponses.add(Stub.signed(400, "{\"code\":\"INVALID_REQUEST\",\"message\":\"参数错误\"}"));
        assertUnknown(() -> client.queryRefund("TK123"), "INVALID_REQUEST");

        queryResponses.add(Stub.signed(500, "{\"code\":\"SYSTEM_ERROR\",\"message\":\"系统繁忙\"}"));
        assertUnknown(() -> client.queryRefund("TK123"), "SYSTEM_ERROR");
    }

    @Test
    void rejectsInvalidArgumentsAndDisabledClient() {
        var client = client();
        assertThatThrownBy(() -> client.refund(new WechatPayClient.RefundOrder("ZF123", "BAD", 100, 100)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.refund(new WechatPayClient.RefundOrder("ZF123", "TK123", 101, 100)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.queryRefund("BAD")).isInstanceOf(IllegalArgumentException.class);

        var disabled = new WechatPayClient(new WechatPayProperties(false, "wx-app", "1900000109", "k".repeat(32),
                "MERCHANT_SERIAL_1", merchantPrivateKey, platformPublicKey, SERIAL, NOTIFY, REFUND_NOTIFY,
                baseUrl, 1, 2), json, CLOCK);
        assertThatThrownBy(() -> disabled.refund(new WechatPayClient.RefundOrder("ZF123", "TK123", 100, 100)))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> assertThat(((WechatPayException) error).kind())
                        .isEqualTo(WechatPayException.Kind.DISABLED));
        assertThatThrownBy(() -> disabled.queryRefund("TK123"))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> assertThat(((WechatPayException) error).kind())
                        .isEqualTo(WechatPayException.Kind.DISABLED));
    }

    private void assertUnknown(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> {
                    var failure = (WechatPayException) error;
                    assertThat(failure.kind()).isEqualTo(WechatPayException.Kind.UNKNOWN);
                    assertThat(failure.upstreamCode()).isEqualTo(code);
                });
    }

    private WechatPayClient client() {
        return new WechatPayClient(new WechatPayProperties(true, "wx-app", "1900000109", "k".repeat(32),
                "MERCHANT_SERIAL_1", merchantPrivateKey, platformPublicKey, SERIAL, NOTIFY, REFUND_NOTIFY,
                baseUrl, 1, 2), json, CLOCK);
    }

    private void capture(HttpExchange exchange) throws IOException {
        lastMethod.set(exchange.getRequestMethod());
        lastPath.set(exchange.getRequestURI().toString());
        lastAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
        lastBody.set(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
    }

    private void respond(HttpExchange exchange, Stub stub) throws IOException {
        Stub value = stub == null ? Stub.signed(500, "{\"code\":\"SYSTEM_ERROR\"}") : stub;
        byte[] body = value.body().getBytes(UTF_8);
        if (value.signed()) {
            signResponse(exchange, value.body(), value.serial());
        }
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(value.status(), body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static void signResponse(HttpExchange exchange, String body, String serial) throws IOException {
        try {
            String timestamp = Long.toString(NOW.getEpochSecond());
            String nonce = "server-nonce";
            String message = timestamp + "\n" + nonce + "\n" + body + "\n";
            exchange.getResponseHeaders().add("Wechatpay-Timestamp", timestamp);
            exchange.getResponseHeaders().add("Wechatpay-Nonce", nonce);
            exchange.getResponseHeaders().add("Wechatpay-Serial", serial);
            exchange.getResponseHeaders().add("Wechatpay-Signature", sign(platform.getPrivate(), message));
        } catch (Exception failure) {
            throw new IOException(failure);
        }
    }

    private static String header(String authorization, String name) {
        Matcher matcher = Pattern.compile(name + "=\"([^\"]+)\"").matcher(authorization);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n" + Base64.getMimeEncoder(64, "\n".getBytes(UTF_8)).encodeToString(der)
                + "\n-----END " + type + "-----";
    }

    private static String sign(PrivateKey key, String message) throws Exception {
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(key);
        signature.update(message.getBytes(UTF_8));
        return Base64.getEncoder().encodeToString(signature.sign());
    }

    private static boolean verify(java.security.PublicKey key, String message, String signature) throws Exception {
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(key);
        verifier.update(message.getBytes(UTF_8));
        return verifier.verify(Base64.getDecoder().decode(signature));
    }
}
