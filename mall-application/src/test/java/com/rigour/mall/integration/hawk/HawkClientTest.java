package com.rigour.mall.integration.hawk;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.hawk.api.HawkDashboard.Mode;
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

class HawkClientTest {
    private final JsonMapper json = new JsonMapper();
    private final String basic = UUID.randomUUID().toString();
    private final String personal = UUID.randomUUID().toString();
    private HttpServer server;
    private HawkTransport transport;
    private HawkClient client;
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
        client = new HawkClient(transport, json);
    }

    @AfterEach
    void stop() {
        transport.close();
        server.stop(0);
    }

    @Test
    void signsExactUtf8WithSeparateKeysAndUsesReportedSecondsWithoutExtrapolation() throws Exception {
        reply = detail("""
                {"deviceId":"101","clubId":"10","status":2,"lastOnlineTime":"2026-12-15T23:45:00.123+08:00",
                "onlineSeconds":90001,"cooperationType":2,"endDate":"2026-12-18","contractNeedsReview":false}
                """);
        var device = client.devices(42, "10", " 一楼 ", 1, 20).items().getFirst();
        assertThat(device.onlineSeconds()).isEqualTo(90001);
        assertThat(device.status()).isEqualTo(2);
        assertThat(device.lastOnlineTime().toInstant()).isEqualTo(Instant.parse("2026-12-15T15:45:00.123Z"));
        assertThat(json.readTree(body).get("keyword").asString()).isEqualTo("一楼");
        verifySignature("devices", basic);
        var nonce = headers.getFirst("X-Hawk-Nonce");

        reply = detail("""
                {"recordId":"1","userId":"u-1","clubId":"10","deviceId":"101","mode":"TRAINING",
                "deviceName":"智训一体机","deviceSn":"S-1","questionName":"自由训练","shotCount":12,
                "endedAt":"2026-12-16T12:00:00+08:00"}
                """);
        var activity = client.activities(42, null, "10", "101", Mode.TRAINING, 1, 20);
        assertThat(activity.items().getFirst().durationSeconds()).isNull();
        assertThat(activity.items().getFirst().deviceName()).isEqualTo("智训一体机");
        assertThat(activity.items().getFirst().deviceSn()).isEqualTo("S-1");
        assertThat(activity.items().getFirst().questionName()).isEqualTo("自由训练");
        assertThat(activity.items().getFirst().shotCount()).isEqualTo(12);
        verifySignature("activities", personal);
        assertThat(headers.getFirst("X-Hawk-Nonce")).isNotEqualTo(nonce);
        assertThat(json.readTree(body).has("userId")).isFalse();
        assertThat(json.readTree(body).get("mode").asString()).isEqualTo("TRAINING");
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

    @Test
    void rejectsMismatchedDeviceUserOrModeAndMissingPageRows() {
        reply = detail("""
                {"deviceId":"101","clubId":"11","contractNeedsReview":true}
                """);
        assertThatThrownBy(() -> client.devices(42, "10", null, 1, 20)).isInstanceOf(BizException.class);
        reply = detail("""
                {"recordId":"1","userId":"u-1","clubId":"10","deviceId":"101","mode":"AI",
                "endedAt":"2026-12-16T12:00:00+08:00"}
                """);
        assertThatThrownBy(() -> client.activities(42, "u-2", null, null, null, 1, 20)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> client.activities(42, null, "11", "101", null, 1, 20)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> client.activities(42, "u-1", null, null, Mode.MANUAL, 1, 20)).isInstanceOf(BizException.class);
        reply = detail("");
        assertThatThrownBy(() -> client.devices(42, "10", null, 1, 20)).isInstanceOf(BizException.class);
    }

    @Test
    void validatesFiltersAndConfigurationBeforeSending() {
        assertThatThrownBy(() -> client.devices(42, "2147483648", null, 1, 20)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> client.users(42, null, 1, 101, false)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> client.clubs(42, "店".repeat(65), 1, 20, false)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> client.activities(42, "u-1", "10", "101", null, 1, 20)).isInstanceOf(BizException.class);
        for (String invalid : new String[] {"", "http://example.invalid", "https://a:b@example.invalid", url + "?p=x"}) {
            try (var bad = new HawkTransport(json, invalid, basic, personal)) {
                assertThatThrownBy(() -> new HawkClient(bad, json).clubs(42, null, 1, 20, false))
                        .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.HAWK_UNAVAILABLE));
            }
        }
        for (String key : new String[] {"", "short", basic}) {
            try (var bad = new HawkTransport(json, url, basic, key)) {
                assertThatThrownBy(() -> new HawkClient(bad, json).users(42, null, 1, 20, false))
                        .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.httpStatus()).isEqualTo(503));
            }
        }
        assertThat(body).isNull();
    }

    @Test
    void failsClosedOnUnmaskedPhoneOrIncompleteExport() {
        reply = """
                {"code":0,"data":{"total":1,"pageNum":1,"pageSize":5000,
                "summary":{"userCount":1,"todayUsers":0,"yesterdayUsers":0,"last30Users":0},
                "items":[{"userId":"u-1","maskedPhone":"13000000000","aiCount":0,"manualCount":0,
                "challengeCount":0,"endgameCount":0,"arenaCount":0,"trainingCount":0,"gradingCount":0}]}}
                """;
        assertThatThrownBy(() -> client.users(42, "用户", 1, 100, true))
                .isInstanceOf(BizException.class).hasMessageNotContaining("13000000000");
        var query = json.readTree(body);
        assertThat(query.get("pageSize").asInt()).isEqualTo(100);
        assertThat(query.get("keyword").asString()).isEqualTo("用户");
        assertThat(query.get("export").asBoolean()).isTrue();
        reply = reply.replace("13000000000", "130****0000");
        assertThat(client.users(42, "用户", 1, 100, true).items()).hasSize(1);
        reply = reply.replace("\"total\":1", "\"total\":5001");
        assertThatThrownBy(() -> client.users(42, null, 1, 100, true))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.httpStatus()).isEqualTo(400));
    }

    @Test
    void upstreamErrorsNeverBecomeSuccessfulEmptyResultsOrEmployeeLogout() {
        for (String invalid : new String[] {"", "sensitive", "{\"code\":-1}", "{\"data\":{}}", "x".repeat(1048577)}) {
            reply = invalid;
            expectUnavailable();
        }
        reply = "sensitive";
        for (int failure : new int[] {302, 401, 403, 500}) {
            status = failure;
            expectUnavailable();
        }
        status = 404;
        assertThatThrownBy(() -> client.devices(42, "10", null, 1, 20))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.httpStatus()).isEqualTo(404));
        status = 400;
        assertThatThrownBy(() -> client.clubs(42, null, 1, 100, true))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.httpStatus()).isEqualTo(400));
    }

    private void expectUnavailable() {
        assertThatThrownBy(() -> client.clubs(42, null, 1, 20, false))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.httpStatus()).isEqualTo(502))
                .hasMessageNotContaining("sensitive");
    }

    private String detail(String row) {
        return "{\"code\":0,\"data\":{\"total\":1,\"pageNum\":1,\"pageSize\":20,\"items\":[" + row + "]}}";
    }

    @Test
    void scopesDeviceTabsAndRejectsForeignRows() throws Exception {
        reply = detail("""
                {"deviceId":"101","clubId":"10","source":"TIMEOUT","newStatus":0,"previousStatus":1,
                "changedAt":"2026-12-16T12:00:00+08:00"}
                """);
        assertThat(client.statusEvents(42, "10", "101", 1, 20).items().getFirst().source()).isEqualTo("TIMEOUT");
        verifySignature("status-events", basic);
        assertThatThrownBy(() -> client.statusEvents(42, "11", "101", 1, 20)).isInstanceOf(BizException.class);
        reply = detail("""
                {"deviceId":"101","clubId":"10","endDate":"2027-01-01"}
                """);
        assertThat(client.renewals(42, "10", "101", 1, 20).items()).hasSize(1);
        verifySignature("renewals", basic);
        reply = detail("""
                {"deviceId":"101","clubId":"10","userId":"u-1","activityCount":2,
                "lastPlayedAt":"2026-12-16T12:00:00+08:00","maskedPhone":"130****0000"}
                """);
        assertThat(client.players(42, "10", "101", 1, 20).items().getFirst().activityCount()).isEqualTo(2);
        verifySignature("players", personal);
        reply = reply.replace("130****0000", "13000000000");
        assertThatThrownBy(() -> client.players(42, "10", "101", 1, 20)).isInstanceOf(BizException.class);
    }
}
