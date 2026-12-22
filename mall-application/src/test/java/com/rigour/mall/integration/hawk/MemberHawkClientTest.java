package com.rigour.mall.integration.hawk;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.hawk.api.HawkError;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MemberHawkClientTest {
    private final JsonMapper json = new JsonMapper();
    private final String basic = UUID.randomUUID().toString();
    private final String personal = UUID.randomUUID().toString();
    private HttpServer server;
    private HawkTransport transport;
    private MemberHawkClient client;
    private String url;
    private volatile String requestPath;
    private volatile String body;
    private volatile Headers headers;
    private volatile int status = 200;
    private volatile String reply;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/app", exchange -> {
            try (exchange) {
                requestPath = exchange.getRequestURI().toString();
                headers = exchange.getRequestHeaders();
                body = new String(exchange.getRequestBody().readAllBytes(), UTF_8);
                byte[] bytes = reply.getBytes(UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + "/app/";
        transport = new HawkTransport(json, url, basic, personal);
        client = new MemberHawkClient(transport, json);
    }

    @AfterEach
    void stop() {
        transport.close();
        server.stop(0);
    }

    @Test
    void signsMemberPhoneWithServiceKeyAndUsesMemberIdAsActor() throws Exception {
        reply = detail("""
                {"clubId":"10","clubName":"我管理的店","province":"浙江省","city":"杭州市","deviceCount":2,
                "purchaseCount":1,"rentCount":1,"onlineCount":1,"unknownOwnershipCount":0}
                """, "clubs");
        var clubs = client.clubs(42, "13800000001", 1, 20);
        assertThat(clubs.total()).isEqualTo(1);
        assertThat(clubs.items().getFirst().clubName()).isEqualTo("我管理的店");
        assertThat(requestPath).isEqualTo("/app/internal/hawk/v1/member/clubs");
        assertThat(json.readTree(body).get("phone").asString()).isEqualTo("13800000001");
        assertThat(json.readTree(body).get("pageNum").asInt()).isEqualTo(1);
        verifySignature("member/clubs", basic);

        reply = detail("""
                {"clubId":"10","deviceId":"101","sn":"S-1","deviceName":"智训一体机","site":"1号台","status":1,
                "lastOnlineTime":"2026-12-21T10:00:00.000+08:00","onlineSeconds":3600,"cooperationType":1,
                "startDate":"2026-01-01","endDate":"2027-01-01","contractNeedsReview":false}
                """, "devices");
        var devices = client.devices(42, "13800000001", "10", " 一体机 ", 1, 20);
        assertThat(devices.items().getFirst().cooperationType()).isEqualTo(1);
        assertThat(devices.items().getFirst().endDate().toString()).isEqualTo("2027-01-01");
        assertThat(requestPath).isEqualTo("/app/internal/hawk/v1/member/devices");
        assertThat(json.readTree(body).get("clubId").asString()).isEqualTo("10");
        assertThat(json.readTree(body).get("keyword").asString()).isEqualTo("一体机");
        verifySignature("member/devices", basic);
    }

    @Test
    void rejectsPhoneBeforeCallingAndNeverUsesPersonalKey() {
        assertThatThrownBy(() -> client.clubs(42, "01088888888", 1, 20))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.reason()).isSameAs(HawkError.MEMBER_PHONE_REQUIRED));
        assertThatThrownBy(() -> client.devices(42, null, "10", null, 1, 20))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.httpStatus()).isEqualTo(403));
        assertThatThrownBy(() -> client.devices(42, "13800000001", "0", null, 1, 20))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> client.clubs(42, "13800000001", 1, 101)).isInstanceOf(BizException.class);
        assertThat(body).isNull();
        for (String[] keys : new String[][] {{"", personal}, {"short", personal}, {basic, basic}}) {
            try (var bad = new HawkTransport(json, url, keys[0], keys[1])) {
                assertThatThrownBy(() -> new MemberHawkClient(bad, json).clubs(42, "13800000001", 1, 20))
                        .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.httpStatus()).isEqualTo(503));
            }
        }
        assertThat(body).isNull();
    }

    @Test
    void rejectsForeignClubRowAndMapsUpstreamFailures() {
        reply = detail("""
                {"clubId":"11","deviceId":"101","contractNeedsReview":true}
                """, "devices");
        assertThatThrownBy(() -> client.devices(42, "13800000001", "10", null, 1, 20))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.HAWK_UPSTREAM_FAILURE));
        reply = "{\"code\":0,\"data\":{\"total\":1,\"pageNum\":1,\"pageSize\":20,\"items\":[{\"clubId\":\"10\",\"deviceCount\":-1}]}}";
        assertThatThrownBy(() -> client.clubs(42, "13800000001", 1, 20))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.httpStatus()).isEqualTo(502));
        reply = "";
        assertThatThrownBy(() -> client.clubs(42, "13800000001", 1, 20)).isInstanceOf(BizException.class);

        status = 404;
        reply = "{\"code\":404}";
        assertThatThrownBy(() -> client.devices(42, "13800000001", "10", null, 1, 20))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.reason()).isSameAs(HawkError.MEMBER_CLUB_NOT_VISIBLE);
                    assertThat(e.httpStatus()).isEqualTo(404);
                });
        status = 400;
        assertThatThrownBy(() -> client.clubs(42, "13800000001", 1, 20))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.httpStatus()).isEqualTo(400));
        status = 500;
        reply = "sensitive";
        assertThatThrownBy(() -> client.clubs(42, "13800000001", 1, 20))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.httpStatus()).isEqualTo(502);
                    assertThat(e.getMessage()).doesNotContain("sensitive");
                });
    }

    private void verifySignature(String route, String secret) throws Exception {
        String path = "/internal/hawk/v1/" + route;
        assertThat(requestPath).isEqualTo("/app" + path);
        assertThat(headers.getFirst("X-Hawk-Actor")).isEqualTo("42");
        String time = headers.getFirst("X-Hawk-Time");
        String nonce = headers.getFirst("X-Hawk-Nonce");
        assertThat(Math.abs(Instant.now().getEpochSecond() - Long.parseLong(time))).isLessThan(60);
        assertThat(UUID.fromString(nonce).toString()).isEqualTo(nonce);
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(UTF_8), "HmacSHA256"));
        String text = String.join("\n", "POST", path, "42", time, nonce, body);
        assertThat(headers.getFirst("X-Hawk-Signature")).isEqualTo(HexFormat.of().formatHex(mac.doFinal(text.getBytes(UTF_8))));
    }

    private String detail(String row, String resource) {
        return "{\"code\":0,\"data\":{\"total\":1,\"pageNum\":1,\"pageSize\":20,\"summary\":null,\"items\":[" + row + "]}}";
    }
}
