package com.rigour.mall;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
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
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class HawkWorkflowTest extends AdminHttpTestSupport {
    private static final AtomicInteger CALLS = new AtomicInteger();
    private static HttpServer source;
    @Autowired StringRedisTemplate tokens;

    @DynamicPropertySource
    static void source(DynamicPropertyRegistry registry) throws IOException {
        source = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var mapper = new JsonMapper();
        source.createContext("/internal/hawk/v1/", exchange -> {
            try (exchange) {
                CALLS.incrementAndGet();
                var body = mapper.readTree(exchange.getRequestBody());
                var route = exchange.getRequestURI().getPath();
                boolean export = body.path("export").asBoolean(false);
                int size = export ? 5000 : body.get("pageSize").asInt();
                String resource = route.substring(route.lastIndexOf('/') + 1);
                String data;
                if (route.contains("/member/")) {
                    data = resource.equals("clubs")
                            ? """
                            "items":[{"clubId":"10","clubName":"我管理的店","province":"浙江省","city":"杭州市",
                            "deviceCount":1,"purchaseCount":0,"rentCount":1,"onlineCount":1,"unknownOwnershipCount":0}],
                            "total":1
                            """
                            : """
                            "items":[{"clubId":"10","deviceId":"101","sn":"S-1","deviceName":"智训一体机","site":"1号台",
                            "status":1,"lastOnlineTime":"2026-12-21T10:00:00.000+08:00","onlineSeconds":3600,
                            "cooperationType":1,"startDate":"2026-01-01","endDate":"2027-01-01",
                            "contractNeedsReview":false}],"total":1
                            """;
                } else {
                    data = switch (resource) {
                        case "clubs" -> """
                                "items":[{"clubId":"10","clubName":"=测试店","deviceCount":0,"purchaseCount":0,
                                "rentCount":0,"onlineCount":0,"unknownOwnershipCount":0,"phone":"private"}],
                                "summary":{"clubCount":1,"deviceCount":0,"purchaseCount":0,"rentCount":0,
                                "onlineCount":0,"unknownOwnershipCount":0},"total":1
                                """;
                        case "users" -> """
                                "items":[{"userId":"u-1","userName":"测试","maskedPhone":"130****0000","aiCount":1,
                                "manualCount":0,"challengeCount":0,"endgameCount":0,"arenaCount":0,"trainingCount":0,
                                "gradingCount":0,"latestActivityAt":"2026-12-16T09:00:00+08:00"}],"total":1,
                                "summary":{"userCount":1,"todayUsers":1,"yesterdayUsers":0,"last30Users":1}
                                """;
                        default -> "\"items\":[],\"total\":0";
                    };
                }
                byte[] bytes = ("{\"code\":0,\"data\":{\"pageNum\":1,\"pageSize\":" + size + "," + data + "}}")
                        .getBytes(UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        source.start();
        registry.add("mall.hawk.base-url", () -> "http://127.0.0.1:" + source.getAddress().getPort());
        registry.add("mall.hawk.service-secret", UUID.randomUUID()::toString);
        registry.add("mall.hawk.personal-secret", UUID.randomUUID()::toString);
    }

    @AfterAll
    static void shutdownSource() {
        if (source != null) {
            source.stop(0);
        }
    }

    @Test
    void memberReadsOnlyManagedClubsAndDevicesByVerifiedPhone() throws Exception {
        jdbc.update("""
                INSERT INTO identity_user (id,user_no,display_name,verified_phone,phone_verified_at)
                VALUES (97001,'UY-97001','已核验会员','13800000001',UTC_TIMESTAMP(6)),
                       (97002,'UY-97002','未核验会员',NULL,NULL)
                """);
        String base = "http://127.0.0.1:" + port + "/api/mini/v1/hawk";
        var http = HttpClient.newHttpClient();
        assertThat(get(base + "/clubs", null, http).statusCode()).isEqualTo(401);
        int before = CALLS.get();
        var unverified = get(base + "/clubs", token(97002), http);
        assertThat(unverified.statusCode()).isEqualTo(403);
        assertThat(json.readTree(unverified.body()).get("reasonCode").asString()).isEqualTo("77000001");
        assertThat(get(base + "/clubs/10/devices", token(97002), http).statusCode()).isEqualTo(403);
        assertThat(CALLS.get()).isEqualTo(before);

        String verified = token(97001);
        var clubsResponse = get(base + "/clubs?page=1&size=20", verified, http);
        assertThat(clubsResponse.statusCode()).as(clubsResponse.body()).isEqualTo(200);
        JsonNode clubs = json.readTree(clubsResponse.body());
        assertThat(clubs.get("total").asLong()).isEqualTo(1);
        assertThat(clubs.at("/items/0/clubName").asString()).isEqualTo("我管理的店");
        assertThat(clubsResponse.body()).doesNotContain("13800000001", "phone");
        var devicesResponse = get(base + "/clubs/10/devices?keyword=" + java.net.URLEncoder.encode("一体机", UTF_8), verified, http);
        assertThat(devicesResponse.statusCode()).as(devicesResponse.body()).isEqualTo(200);
        JsonNode devices = json.readTree(devicesResponse.body());
        assertThat(devices.at("/items/0/deviceId").asString()).isEqualTo("101");
        assertThat(devices.at("/items/0/startDate").asString()).isEqualTo("2026-01-01");
        assertThat(devices.toString()).doesNotContain("userId", "userName", "phone");

        int afterCalls = CALLS.get();
        assertThat(get(base + "/clubs/0/devices", verified, http).statusCode()).isEqualTo(400);
        assertThat(get(base + "/clubs/999999999999/devices", verified, http).statusCode()).isEqualTo(400);
        assertThat(get(base + "/clubs/10/devices?size=101", verified, http).statusCode()).isEqualTo(400);
        assertThat(CALLS.get()).isEqualTo(afterCalls);
    }

    private HttpResponse<String> get(String url, String token, HttpClient http) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url)).GET();
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String token(long userId) {
        byte[] opaque = new byte[32];
        new SecureRandom().nextBytes(opaque);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(opaque);
        tokens.opsForValue().set("rigour:mall:auth:mini:token:" + token, userId + "|1", Duration.ofMinutes(10));
        return token;
    }

    @Test
    void publishesDistinctDashboardSchemasAndDownloadTypes() throws Exception {
        var request = HttpRequest.newBuilder(uri("").resolve("/v3/api-docs")).GET().build();
        try (var http = HttpClient.newHttpClient()) {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            var docs = json.readTree(response.body());
            var schemas = docs.get("components").get("schemas");
            assertThat(schemas.get("HawkUserSummary").get("properties").has("last30Users")).isTrue();
            assertThat(schemas.get("HawkClubSummary").get("properties").has("onlineCount")).isTrue();
            var paths = docs.get("paths");
            for (String endpoint : List.of("clubs", "users", "devices", "activities")) {
                var responses = paths.get("/api/admin/v1/hawk/" + endpoint).get("get").get("responses");
                assertThat(responses.has("502")).as("%s 错误响应 %s", endpoint, responses).isTrue();
                assertThat(responses.has("200")).as("%s 成功响应 %s", endpoint, responses).isTrue();
                assertThat(responses.get("200").has("content")).as("%s 成功结构 %s", endpoint, responses).isTrue();
            }
            var export = paths.get("/api/admin/v1/hawk/users/export").get("get").get("responses").get("200");
            assertThat(export.get("content").has("text/csv")).isTrue();
        }
    }

    @Test
    void staffReadClubsButPersonalRecordsAndExportsRequireIndependentGrants() throws Exception {
        var admin = new Browser();
        admin.login("developer", BOOTSTRAP, 200);
        var id = admin.write("POST", "system/accounts", account("hawk-staff", 1L, "FINANCE"), 201)
                .get("id").asString();
        var basic = new Browser();
        assertThat(basic.get("hawk/clubs").statusCode()).isEqualTo(401);
        basic.login("hawk-staff", EMPLOYEE_PASSWORD, 200);
        var permissions = basic.read("session/me").get("permissions");
        assertThat(permissions.get("hawkClubs").asString()).isEqualTo("ALL");
        assertThat(permissions.has("hawkUsers")).isFalse();
        var page = basic.read("hawk/clubs?export=true");
        assertThat(page.get("size").asInt()).isEqualTo(20);
        assertThat(page.toString()).contains("测试店").doesNotContain("private");
        assertThat(basic.read("hawk/devices?clubId=10").get("total").asInt()).isZero();
        int before = CALLS.get();
        for (String path : List.of("users", "activities?userId=u-1", "activities?clubId=10&deviceId=101",
                "players?clubId=10&deviceId=101", "users/export", "clubs/export", "renewal-orders?clubId=10")) {
            assertThat(basic.get("hawk/" + path).statusCode()).as(path).isEqualTo(403);
        }
        assertThat(CALLS.get()).isEqualTo(before);

        admin.write("POST", "system/roles", Map.of("code", "HAWK_READER", "name", "鹰眼测试角色",
                "enabled", true, "grants", List.of(grant("hawkUsers", "ALL"), grant("hawkClubs", "ALL"),
                        grant("hawkClubs.export", "ALL"), grant("hawkClubs.renewals", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("hawk-reader", 1L, "HAWK_READER"), 201);
        var reader = new Browser();
        reader.login("hawk-reader", EMPLOYEE_PASSWORD, 200);
        assertThat(reader.read("hawk/users").toString()).contains("130****0000");
        assertThat(reader.read("hawk/renewal-orders?clubId=10").path("total").asInt()).isZero();
        reader.read("hawk/activities?userId=u-1&mode=AI");
        reader.read("hawk/activities?clubId=10&deviceId=101");
        assertThat(reader.get("hawk/activities?deviceId=101").statusCode()).isEqualTo(400);
        assertThat(reader.get("hawk/users/export").statusCode()).isEqualTo(403);
        var clubs = reader.download("hawk/clubs/export");
        assertThat(clubs.statusCode()).isEqualTo(200);
        assertThat(new String(clubs.body(), UTF_8)).startsWith("\uFEFF").contains("'=测试店").doesNotContain("private");
        var users = admin.download("hawk/users/export?keyword=13000000000");
        assertThat(users.statusCode()).isEqualTo(200);
        assertThat(new String(users.body(), UTF_8)).contains("130****0000", "2026-12-16 09:00:00");
        // 客户端收到完整文件时，服务端可能还在写入导出审计。
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() ->
                assertThat(jdbc.queryForList(
                        "SELECT target FROM iam_audit WHERE area='鹰眼设备' AND action_name LIKE '导出%'",
                        String.class)).containsExactly("1 行", "1 行"));

        jdbc.update("UPDATE iam_menu SET enabled=0 WHERE id=220");
        try {
            assertThat(reader.get("hawk/activities?clubId=10&deviceId=101").statusCode()).isEqualTo(403);
            assertThat(reader.get("hawk/clubs/export").statusCode()).isEqualTo(403);
            int disabled = CALLS.get();
            assertThat(reader.get("hawk/renewal-orders?clubId=10").statusCode()).isEqualTo(403);
            assertThat(CALLS.get()).isEqualTo(disabled);
            assertThat(basic.get("hawk/clubs").statusCode()).isEqualTo(403);
            reader.read("hawk/activities?userId=u-1");
        } finally {
            jdbc.update("UPDATE iam_menu SET enabled=1 WHERE id=220");
        }
        admin.write("PUT", "system/accounts/" + id + "/status", Map.of("version", 1, "enabled", false), 204);
        assertThat(basic.get("hawk/clubs").statusCode()).isEqualTo(401);
    }
}
