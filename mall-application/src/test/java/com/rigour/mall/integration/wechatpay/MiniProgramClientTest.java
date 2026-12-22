package com.rigour.mall.integration.wechatpay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class MiniProgramClientTest {
    private static final String TOKEN_OK = "{\"access_token\":\"tok_1\",\"expires_in\":7200}";
    private static final String PHONE_OK = "{\"errcode\":0,\"errmsg\":\"ok\",\"phone_info\":"
            + "{\"phoneNumber\":\"+8613800138000\",\"purePhoneNumber\":\"13800138000\",\"countryCode\":\"86\"}}";

    private HttpServer server;
    private String baseUrl;
    private final AtomicReference<String> lastQuery = new AtomicReference<>();
    private final AtomicReference<Integer> status = new AtomicReference<>(200);
    private final AtomicReference<String> responseBody = new AtomicReference<>("{}");
    private final Queue<String> tokenResponses = new ConcurrentLinkedQueue<>();
    private final Queue<String> phoneResponses = new ConcurrentLinkedQueue<>();
    private final List<String> tokenBodies = Collections.synchronizedList(new ArrayList<>());
    private final List<String> phoneQueries = Collections.synchronizedList(new ArrayList<>());
    private final List<String> phoneBodies = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger tokenCalls = new AtomicInteger();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/sns/jscode2session", exchange -> {
            lastQuery.set(exchange.getRequestURI().getRawQuery());
            respond(exchange, responseBody.get());
        });
        server.createContext("/cgi-bin/stable_token", exchange -> {
            tokenCalls.incrementAndGet();
            tokenBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String next = tokenResponses.poll();
            respond(exchange, next == null ? TOKEN_OK : next);
        });
        server.createContext("/wxa/business/getuserphonenumber", exchange -> {
            phoneQueries.add(exchange.getRequestURI().getRawQuery());
            phoneBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String next = phoneResponses.poll();
            respond(exchange, next == null ? PHONE_OK : next);
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void respond(com.sun.net.httpserver.HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status.get(), bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void exchangesCodeForOpenIdAndUnionIdWithoutLeakingSecretInError() {
        responseBody.set("{\"openid\":\"oTest_123\",\"session_key\":\"sk\",\"unionid\":\"u_123\"}");
        var client = client("wx-app", "secret-value");
        var identity = client.jscode2session("code 1");
        assertThat(identity.openId()).isEqualTo("oTest_123");
        assertThat(identity.unionId()).isEqualTo("u_123");
        assertThat(lastQuery.get()).contains("appid=wx-app").contains("secret=secret-value")
                .contains("js_code=code+1").contains("grant_type=authorization_code");
    }

    @Test
    void classifiesInvalidCodeUpstreamErrorAndTransportFailures() {
        var client = client("wx-app", "secret-value");
        responseBody.set("{\"errcode\":40029,\"errmsg\":\"invalid code\"}");
        assertThatThrownBy(() -> client.jscode2session("bad"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> {
                    var mini = (WechatMiniException) error;
                    assertThat(mini.kind()).isEqualTo(WechatMiniException.Kind.INVALID_CODE);
                    assertThat(mini.upstreamCode()).isEqualTo("40029");
                    assertThat(mini.getMessage()).doesNotContain("secret-value");
                });

        responseBody.set("{\"errcode\":-1,\"errmsg\":\"system busy\"}");
        assertThatThrownBy(() -> client.jscode2session("busy"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> {
                    var mini = (WechatMiniException) error;
                    assertThat(mini.kind()).isEqualTo(WechatMiniException.Kind.UNAVAILABLE);
                    assertThat(mini.upstreamCode()).isEqualTo("-1");
                });

        status.set(500);
        responseBody.set("oops");
        assertThatThrownBy(() -> client.jscode2session("down"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> assertThat(((WechatMiniException) error).upstreamCode()).isEqualTo("HTTP_500"));

        status.set(200);
        responseBody.set("{\"session_key\":\"sk\"}");
        assertThatThrownBy(() -> client.jscode2session("missing"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> assertThat(((WechatMiniException) error).upstreamCode()).isEqualTo("INVALID_RESPONSE"));

        responseBody.set("not-json");
        assertThatThrownBy(() -> client.jscode2session("garbled"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> assertThat(((WechatMiniException) error).kind())
                        .isEqualTo(WechatMiniException.Kind.UNAVAILABLE));
    }

    @Test
    void rejectsDisabledCredentialsWithoutCallingWechat() {
        var disabled = new MiniProgramClient(
                new WechatMiniProperties("wx-app", "", baseUrl, 1, 1), new ObjectMapper());
        assertThatThrownBy(() -> disabled.jscode2session("code"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> assertThat(((WechatMiniException) error).kind())
                        .isEqualTo(WechatMiniException.Kind.DISABLED));
        assertThatThrownBy(() -> disabled.getPhoneNumber("code"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> assertThat(((WechatMiniException) error).kind())
                        .isEqualTo(WechatMiniException.Kind.DISABLED));
        assertThat(lastQuery.get()).isNull();
        assertThat(tokenCalls.get()).isZero();
        assertThat(phoneQueries).isEmpty();
    }

    @Test
    void dropsInvalidUnionIdAndKeepsValidOpenId() {
        responseBody.set("{\"openid\":\"oTest_123\",\"unionid\":\"bad union id\"}");
        var identity = client("wx-app", "secret-value").jscode2session("code");
        assertThat(identity.openId()).isEqualTo("oTest_123");
        assertThat(identity.unionId()).isNull();
    }

    @Test
    void cachesAccessTokenAndExchangesPhoneCode() {
        var client = client("wx-app", "secret-value");
        var first = client.getPhoneNumber("phone-code");
        var second = client.getPhoneNumber("phone-code");

        assertThat(first.purePhoneNumber()).isEqualTo("13800138000");
        assertThat(first.countryCode()).isEqualTo("86");
        assertThat(second).isEqualTo(first);
        assertThat(tokenCalls.get()).isEqualTo(1);
        assertThat(tokenBodies.getFirst()).contains("\"grant_type\":\"client_credential\"")
                .contains("\"appid\":\"wx-app\"").contains("\"secret\":\"secret-value\"")
                .contains("\"force_refresh\":false");
        assertThat(phoneQueries).hasSize(2).allSatisfy(query -> assertThat(query).isEqualTo("access_token=tok_1"));
        assertThat(phoneBodies).containsOnly("{\"code\":\"phone-code\"}");
    }

    @Test
    void refreshesTokenOnceAndRetriesWhenWechatReportsExpiredCredential() {
        tokenResponses.add(TOKEN_OK);
        tokenResponses.add("{\"access_token\":\"tok_2\",\"expires_in\":7200}");
        phoneResponses.add("{\"errcode\":40001,\"errmsg\":\"invalid credential\"}");
        phoneResponses.add(PHONE_OK);
        var client = client("wx-app", "secret-value");

        var identity = client.getPhoneNumber("phone-code");

        assertThat(identity.purePhoneNumber()).isEqualTo("13800138000");
        assertThat(tokenCalls.get()).isEqualTo(2);
        assertThat(tokenBodies.get(1)).contains("\"force_refresh\":true");
        assertThat(phoneQueries).containsExactly("access_token=tok_1", "access_token=tok_2");
    }

    @Test
    void classifiesPhoneErrorsAndRejectsNonMainlandNumber() {
        var client = client("wx-app", "secret-value");

        phoneResponses.add("{\"errcode\":40029,\"errmsg\":\"invalid code\"}");
        assertThatThrownBy(() -> client.getPhoneNumber("bad"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> {
                    var mini = (WechatMiniException) error;
                    assertThat(mini.kind()).isEqualTo(WechatMiniException.Kind.INVALID_CODE);
                    assertThat(mini.upstreamCode()).isEqualTo("40029");
                });

        phoneResponses.add("{\"errcode\":-1,\"errmsg\":\"system busy\"}");
        assertThatThrownBy(() -> client.getPhoneNumber("busy"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> {
                    var mini = (WechatMiniException) error;
                    assertThat(mini.kind()).isEqualTo(WechatMiniException.Kind.UNAVAILABLE);
                    assertThat(mini.upstreamCode()).isEqualTo("-1");
                });

        phoneResponses.add("{\"errcode\":0,\"phone_info\":{\"purePhoneNumber\":\"+85212345678\","
                + "\"countryCode\":\"852\"}}");
        assertThatThrownBy(() -> client.getPhoneNumber("hk"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> {
                    var mini = (WechatMiniException) error;
                    assertThat(mini.kind()).isEqualTo(WechatMiniException.Kind.INVALID_PHONE);
                    assertThat(mini.upstreamCode()).isEqualTo("INVALID_PHONE");
                });

        phoneResponses.add("{\"errcode\":0,\"phone_info\":{}}");
        assertThatThrownBy(() -> client.getPhoneNumber("missing"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> assertThat(((WechatMiniException) error).kind())
                        .isEqualTo(WechatMiniException.Kind.INVALID_PHONE));
    }

    @Test
    void classifiesTokenEndpointFailureAsUnavailable() {
        tokenResponses.add("{\"errcode\":40013,\"errmsg\":\"invalid appid\"}");
        var client = client("wx-app", "secret-value");
        assertThatThrownBy(() -> client.getPhoneNumber("phone-code"))
                .isInstanceOf(WechatMiniException.class)
                .satisfies(error -> {
                    var mini = (WechatMiniException) error;
                    assertThat(mini.kind()).isEqualTo(WechatMiniException.Kind.UNAVAILABLE);
                    assertThat(mini.upstreamCode()).isEqualTo("40013");
                });
        assertThat(phoneQueries).isEmpty();
    }

    private MiniProgramClient client(String appId, String secret) {
        return new MiniProgramClient(new WechatMiniProperties(appId, secret, baseUrl, 1, 2), new ObjectMapper());
    }
}
