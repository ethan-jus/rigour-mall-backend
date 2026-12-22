package com.rigour.mall.integration.wechatpay;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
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

class WechatPayClientTest {
    private static final String SERIAL = "PUB_KEY_ID_TEST";
    private static final String NOTIFY = "https://mall.example.com/api/callback/v1/wechatpay/payments";
    private static final String REFUND_NOTIFY = "https://mall.example.com/api/callback/v1/wechatpay/refunds";
    private static final Instant NOW = Instant.parse("2026-12-22T02:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static KeyPair merchant;
    private static KeyPair platform;
    private static String merchantPrivateKey;
    private static String platformPublicKey;

    private HttpServer server;
    private String baseUrl;
    private final ObjectMapper json = new ObjectMapper();
    private final Queue<Stub> prepayResponses = new ConcurrentLinkedQueue<>();
    private final Queue<Stub> queryResponses = new ConcurrentLinkedQueue<>();
    private final Queue<Stub> closeResponses = new ConcurrentLinkedQueue<>();
    private final AtomicReference<String> lastMethod = new AtomicReference<>();
    private final AtomicReference<String> lastPath = new AtomicReference<>();
    private final AtomicReference<String> lastAuthorization = new AtomicReference<>();
    private final AtomicReference<String> lastBody = new AtomicReference<>();

    record Stub(int status, String body, boolean signed, String serial) {
        static Stub signed(int status, String body) {
            return new Stub(status, body, true, SERIAL);
        }

        static Stub unsigned(int status, String body) {
            return new Stub(status, body, false, null);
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
        server.createContext("/v3/pay/transactions/jsapi", exchange -> {
            capture(exchange);
            respond(exchange, prepayResponses.poll());
        });
        server.createContext("/v3/pay/transactions/out-trade-no/", exchange -> {
            capture(exchange);
            String path = exchange.getRequestURI().getPath();
            respond(exchange, path.endsWith("/close") ? closeResponses.poll() : queryResponses.poll());
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private void capture(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
        lastMethod.set(exchange.getRequestMethod());
        lastPath.set(exchange.getRequestURI().toString());
        lastAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
        lastBody.set(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
    }

    private void respond(com.sun.net.httpserver.HttpExchange exchange, Stub stub) throws IOException {
        Stub value = stub == null ? Stub.signed(500, "{\"code\":\"SYSTEM_ERROR\"}") : stub;
        if (value.status() == 204) {
            if (value.signed()) {
                signResponse(exchange, "", value.serial());
            }
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }
        byte[] body = value.body().getBytes(UTF_8);
        if (value.signed()) {
            signResponse(exchange, value.body(), value.serial());
        }
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(value.status(), body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static void signResponse(com.sun.net.httpserver.HttpExchange exchange, String body, String serial)
            throws IOException {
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

    @Test
    void prepaySignsRequestBuildsTimeExpireAndReturnsJsapiSignature() throws Exception {
        prepayResponses.add(Stub.signed(200, "{\"prepay_id\":\"wx_prepay_123\"}"));
        var pay = client().prepay(new WechatPayClient.JsapiOrder("ZF123", "  篮球训练服  ", 12345,
                Instant.parse("2026-12-22T02:30:00Z"), "oOpen_1"));

        assertThat(lastMethod.get()).isEqualTo("POST");
        assertThat(lastPath.get()).isEqualTo("/v3/pay/transactions/jsapi");
        JsonNode body = json.readTree(lastBody.get());
        assertThat(body.get("appid").asText()).isEqualTo("wx-app");
        assertThat(body.get("mchid").asText()).isEqualTo("1900000109");
        assertThat(body.get("description").asText()).isEqualTo("篮球训练服");
        assertThat(body.get("out_trade_no").asText()).isEqualTo("ZF123");
        assertThat(body.get("time_expire").asText()).isEqualTo("2026-12-22T10:30:00+08:00");
        assertThat(body.get("notify_url").asText()).isEqualTo(NOTIFY);
        assertThat(body.get("amount").get("total").asInt()).isEqualTo(12345);
        assertThat(body.get("amount").get("currency").asText()).isEqualTo("CNY");
        assertThat(body.get("payer").get("openid").asText()).isEqualTo("oOpen_1");

        String auth = lastAuthorization.get();
        assertThat(auth).startsWith("WECHATPAY2-SHA256-RSA2048 ");
        assertThat(auth).contains("mchid=\"1900000109\"").contains("serial_no=\"MERCHANT_SERIAL_1\"");
        String timestamp = header(auth, "timestamp");
        String nonce = header(auth, "nonce_str");
        String signature = header(auth, "signature");
        String message = "POST\n/v3/pay/transactions/jsapi\n" + timestamp + "\n" + nonce + "\n" + lastBody.get() + "\n";
        assertThat(verify(merchant.getPublic(), message, signature)).isTrue();
        assertThat(timestamp).isEqualTo(Long.toString(NOW.getEpochSecond()));

        assertThat(pay.appId()).isEqualTo("wx-app");
        assertThat(pay.timeStamp()).isEqualTo(timestamp);
        assertThat(pay.packageValue()).isEqualTo("prepay_id=wx_prepay_123");
        assertThat(pay.signType()).isEqualTo("RSA");
        String payMessage = pay.appId() + "\n" + pay.timeStamp() + "\n" + pay.nonceStr() + "\n"
                + pay.packageValue() + "\n";
        assertThat(verify(merchant.getPublic(), payMessage, pay.paySign())).isTrue();
    }

    @Test
    void truncatesDescriptionTo127Characters() {
        prepayResponses.add(Stub.signed(200, "{\"prepay_id\":\"wx_prepay_123\"}"));
        client().prepay(new WechatPayClient.JsapiOrder("ZF123", "商".repeat(200), 100,
                Instant.parse("2026-12-22T02:30:00Z"), "oOpen_1"));
        JsonNode body = json.readTree(lastBody.get());
        assertThat(body.get("description").asText()).hasSize(127);
    }

    @Test
    void classifiesRejectedErrorsAndUnknownFailures() {
        var client = client();

        prepayResponses.add(Stub.signed(400, "{\"code\":\"PARAM_ERROR\",\"message\":\"参数错误\"}"));
        assertThatThrownBy(() -> prepay(client))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> {
                    var pay = (WechatPayException) error;
                    assertThat(pay.kind()).isEqualTo(WechatPayException.Kind.REJECTED);
                    assertThat(pay.upstreamCode()).isEqualTo("PARAM_ERROR");
                });

        prepayResponses.add(Stub.signed(400, "{\"code\":\"ORDERPAID\",\"message\":\"已支付\"}"));
        assertThatThrownBy(() -> prepay(client))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> assertThat(((WechatPayException) error).upstreamCode()).isEqualTo("ORDERPAID"));

        prepayResponses.add(Stub.signed(500, "{\"code\":\"SYSTEM_ERROR\",\"message\":\"系统繁忙\"}"));
        assertThatThrownBy(() -> prepay(client))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> {
                    var pay = (WechatPayException) error;
                    assertThat(pay.kind()).isEqualTo(WechatPayException.Kind.UNKNOWN);
                    assertThat(pay.upstreamCode()).isEqualTo("SYSTEM_ERROR");
                });

        prepayResponses.add(Stub.signed(429, "{\"code\":\"FREQUENCY_LIMITED\"}"));
        assertThatThrownBy(() -> prepay(client))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> {
                    var pay = (WechatPayException) error;
                    assertThat(pay.kind()).isEqualTo(WechatPayException.Kind.UNKNOWN);
                    assertThat(pay.upstreamCode()).isEqualTo("FREQUENCY_LIMITED");
                });
    }

    @Test
    void rejectsResponseWithWrongSerialOrInvalidSignature() {
        var client = client();
        prepayResponses.add(new Stub(200, "{\"prepay_id\":\"wx_prepay_123\"}", true, "PUB_KEY_ID_OTHER"));
        assertThatThrownBy(() -> prepay(client))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> {
                    var pay = (WechatPayException) error;
                    assertThat(pay.kind()).isEqualTo(WechatPayException.Kind.UNKNOWN);
                    assertThat(pay.upstreamCode()).isEqualTo("RESPONSE_SIGNATURE_INVALID");
                });

        prepayResponses.add(new Stub(200, "{\"prepay_id\":\"wx_prepay_123\"}", false, null));
        assertThatThrownBy(() -> prepay(client))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> assertThat(((WechatPayException) error).upstreamCode())
                        .isEqualTo("RESPONSE_SIGNATURE_INVALID"));
    }

    @Test
    void queryMapsTradeStatesAndNotExist() {
        var client = client();

        String response = """
                {"trade_state":"SUCCESS","transaction_id":"4200001","out_trade_no":"ZF123",
                "appid":"wx-app","mchid":"1900000109","success_time":"2026-12-22T10:30:00+08:00",
                "amount":{"total":12345,"currency":"CNY"}}
                """.strip();
        for (String invalid : java.util.List.of(response.replace("ZF123", "ZF124"),
                response.replace("out_trade_no", "absent"), response.replace("wx-app", "another"),
                response.replace("1900000109", "1900000199"), response.replace("12345", "12345.1"),
                response.replace("CNY", "USD"), response.replace("12345", "4294979641"))) {
            queryResponses.add(Stub.signed(200, invalid));
            assertThatThrownBy(() -> client.query("ZF123")).isInstanceOf(WechatPayException.class)
                    .satisfies(error -> assertThat(((WechatPayException) error).kind())
                            .isEqualTo(WechatPayException.Kind.UNKNOWN));
        }
        queryResponses.add(Stub.signed(200, response));
        var paid = client.query("ZF123");
        assertThat(lastMethod.get()).isEqualTo("GET");
        assertThat(lastPath.get()).isEqualTo("/v3/pay/transactions/out-trade-no/ZF123?mchid=1900000109");
        assertThat(paid.tradeState()).isEqualTo("SUCCESS");
        assertThat(paid.transactionId()).isEqualTo("4200001");
        assertThat(paid.successTime()).isEqualTo(Instant.parse("2026-12-22T02:30:00Z"));
        assertThat(paid.totalFen()).isEqualTo(12345);
        assertThat(paid.currency()).isEqualTo("CNY");

        queryResponses.add(Stub.signed(404, "{\"code\":\"ORDER_NOT_EXIST\",\"message\":\"订单不存在\"}"));
        assertThat(client.query("ZF123").tradeState()).isEqualTo("NOT_EXIST");

        queryResponses.add(Stub.signed(400, "{\"code\":\"INVALID_REQUEST\",\"message\":\"参数错误\"}"));
        assertThatThrownBy(() -> client.query("ZF123"))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> assertThat(((WechatPayException) error).kind())
                        .isEqualTo(WechatPayException.Kind.REJECTED));
    }

    @Test
    void closeAcceptsNoContentAndReportsOrderPaid() {
        var client = client();
        closeResponses.add(Stub.signed(204, ""));
        client.close("ZF123");
        assertThat(lastMethod.get()).isEqualTo("POST");
        assertThat(lastPath.get()).isEqualTo("/v3/pay/transactions/out-trade-no/ZF123/close");
        JsonNode body = json.readTree(lastBody.get());
        assertThat(body.get("mchid").asText()).isEqualTo("1900000109");

        closeResponses.add(Stub.unsigned(204, ""));
        client.close("ZF123");

        closeResponses.add(Stub.signed(400, "{\"code\":\"ORDERPAID\",\"message\":\"订单已支付\"}"));
        assertThatThrownBy(() -> client.close("ZF123"))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> {
                    var pay = (WechatPayException) error;
                    assertThat(pay.kind()).isEqualTo(WechatPayException.Kind.REJECTED);
                    assertThat(pay.upstreamCode()).isEqualTo("ORDERPAID");
                });
    }

    @Test
    void disabledClientFailsFastWithoutCallingWechat() {
        var disabled = new WechatPayClient(new WechatPayProperties(false, "wx-app", "1900000109", "k".repeat(32),
                "MERCHANT_SERIAL_1", merchantPrivateKey, platformPublicKey, SERIAL, NOTIFY, REFUND_NOTIFY,
                baseUrl, 1, 2), json, CLOCK);
        assertThatThrownBy(() -> prepay(disabled))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> assertThat(((WechatPayException) error).kind())
                        .isEqualTo(WechatPayException.Kind.DISABLED));
        assertThatThrownBy(() -> disabled.query("ZF123"))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> assertThat(((WechatPayException) error).kind())
                        .isEqualTo(WechatPayException.Kind.DISABLED));
        assertThat(lastMethod.get()).isNull();
    }

    private WechatPayClient.JsapiPay prepay(WechatPayClient client) {
        return client.prepay(new WechatPayClient.JsapiOrder("ZF123", "测试商品", 100,
                Instant.parse("2026-12-22T02:30:00Z"), "oOpen_1"));
    }

    private WechatPayClient client() {
        return new WechatPayClient(new WechatPayProperties(true, "wx-app", "1900000109", "k".repeat(32),
                "MERCHANT_SERIAL_1", merchantPrivateKey, platformPublicKey, SERIAL, NOTIFY, REFUND_NOTIFY,
                baseUrl, 1, 2), json, CLOCK);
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

    private static boolean verify(PublicKey key, String message, String signature) throws Exception {
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(key);
        verifier.update(message.getBytes(UTF_8));
        return verifier.verify(Base64.getDecoder().decode(signature));
    }
}
