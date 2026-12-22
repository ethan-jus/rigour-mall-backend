package com.rigour.mall.integration.wechatpay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class MiniProgramClientTest {
    private HttpServer server;
    private String baseUrl;
    private final AtomicReference<String> lastQuery = new AtomicReference<>();
    private final AtomicReference<Integer> status = new AtomicReference<>(200);
    private final AtomicReference<String> responseBody = new AtomicReference<>("{}");

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/sns/jscode2session", exchange -> {
            lastQuery.set(exchange.getRequestURI().getRawQuery());
            byte[] body = responseBody.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status.get(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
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
        assertThat(lastQuery.get()).isNull();
    }

    @Test
    void dropsInvalidUnionIdAndKeepsValidOpenId() {
        responseBody.set("{\"openid\":\"oTest_123\",\"unionid\":\"bad union id\"}");
        var identity = client("wx-app", "secret-value").jscode2session("code");
        assertThat(identity.openId()).isEqualTo("oTest_123");
        assertThat(identity.unionId()).isNull();
    }

    private MiniProgramClient client(String appId, String secret) {
        return new MiniProgramClient(new WechatMiniProperties(appId, secret, baseUrl, 1, 2), new ObjectMapper());
    }
}
