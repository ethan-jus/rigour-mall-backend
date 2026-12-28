package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.operations.api.Announcements;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.JsonNode;

/** 真实 HTTP、权限、排期、事务和审计。 */
class AnnouncementWorkflowTest extends AdminHttpTestSupport {
    private static final String ADMIN = "announcements";
    private static final String HOME = "/api/mini/v1/home/notices";
    private final Browser admin = new Browser();
    private final HttpClient client = HttpClient.newHttpClient();
    private String token;

    private static final String CACHE_KEY = "rigour:mall:cache:home:v1:notices";
    @Autowired StringRedisTemplate homeRedis;

    @BeforeEach
    void setup() throws Exception {
        homeRedis.delete(CACHE_KEY);
        jdbc.update("DELETE FROM operations_announcement");
        token = admin.write("POST", "auth/login", Map.of("username", "developer", "password", BOOTSTRAP), 200)
                .get("accessToken").asString();
        admin.login("developer", BOOTSTRAP, 200);
    }

    @Test
    void lifecycleFollowsPrototypeDraftRuleAndPublicEndpoints() throws Exception {
        assertThat(admin.read(ADMIN).at("/summary/total").asLong()).isZero();
        assertThat(publicGet(HOME, 200).get("items")).isEmpty();
        assertThat(publicGet(HOME, 200).get("nextChangeAt").isNull()).isTrue();

        var config = draft();
        var key = UUID.randomUUID().toString();
        var id = save(ADMIN, config, key, 201).get("id").asString();
        save(ADMIN, config, key, 409);
        String path = ADMIN + "/" + id;
        var detail = admin.read(path);
        assertThat(detail.get("status").asString()).isEqualTo("PENDING");
        assertThat(detail.get("displayPhase").asString()).isEqualTo("PENDING");
        assertThat(detail.get("visible").asBoolean()).isFalse();
        assertThat(detail.get("title").asString()).isEqualTo("试运营公告");
        assertThat(detail.get("content").asString()).isEqualTo("## 通知\n- 第一项");
        assertThat(detail.get("startAt").asString()).isEqualTo("2025-12-31T16:00:00Z");
        assertThat(admin.read(ADMIN).at("/items/0/content").isNull()).isTrue();
        publicGet(HOME + "/" + id, 404);

        visibility(id, 1, true, 204);
        detail = admin.read(path);
        assertThat(detail.get("status").asString()).isEqualTo("PUBLISHED");
        assertThat(detail.get("displayPhase").asString()).isEqualTo("ACTIVE");
        assertThat(detail.get("visible").asBoolean()).isTrue();
        assertThat(detail.get("firstPublishedAt").isNull()).isFalse();
        String firstPublishedAt = detail.get("firstPublishedAt").asString();
        var card = publicGet(HOME, 200);
        assertThat(homeRedis.getExpire(CACHE_KEY)).isBetween(0L, 30L);
        assertThat(card.at("/items/0/id").asString()).isEqualTo(id);
        assertThat(card.at("/items/0/title").asString()).isEqualTo("试运营公告");
        assertThat(card.get("items").toString()).doesNotContain("content", "updatedBy", "version");
        assertThat(publicGet(HOME + "/" + id, 200).get("content").asString()).isEqualTo("## 通知\n- 第一项");
        visibility(id, 2, true, 409);
        admin.write("DELETE", path + "?version=2", null, 409);

        // 已发布公告可直接编辑，保存后自动回到草稿并下线，首次发布时间保留。
        config.put("version", 2);
        config.put("title", " 更新后的公告 ");
        save(path, config, "edit", 204);
        detail = admin.read(path);
        assertThat(detail.get("title").asString()).isEqualTo("更新后的公告");
        assertThat(detail.get("status").asString()).isEqualTo("PENDING");
        assertThat(detail.get("displayPhase").asString()).isEqualTo("PENDING");
        assertThat(detail.get("firstPublishedAt").asString()).isEqualTo(firstPublishedAt);
        assertThat(detail.get("version").asLong()).isEqualTo(3);
        publicGet(HOME + "/" + id, 404);
        var summary = admin.read(ADMIN).get("summary");
        assertThat(summary.get("pending").asLong()).isOne();
        assertThat(summary.get("visible").asLong()).isZero();

        visibility(id, 3, true, 204);
        assertThat(admin.read(path).get("firstPublishedAt").asString()).isEqualTo(firstPublishedAt);
        visibility(id, 4, false, 204);
        detail = admin.read(path);
        assertThat(detail.get("status").asString()).isEqualTo("OFFLINE");
        assertThat(detail.get("displayPhase").asString()).isEqualTo("OFFLINE");
        assertThat(detail.get("visible").asBoolean()).isFalse();
        publicGet(HOME + "/" + id, 404);
        visibility(id, 5, false, 409);
        visibility(id, 5, true, 204);
        admin.write("DELETE", path + "?version=6", null, 409);
        visibility(id, 6, false, 204);
        admin.write("DELETE", path + "?version=7", null, 204);
        assertThat(admin.read(ADMIN).at("/summary/total").asLong()).isZero();
        admin.write("GET", path, null, 404);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM iam_audit WHERE area='首页公告' AND result='SUCCESS'", Integer.class))
                .isGreaterThanOrEqualTo(8);
    }

    @Test
    void scheduleBoundariesAndValidationAreEnforced() throws Exception {
        var future = draft();
        future.put("startAt", "2098-12-25T00:00:00+08:00");
        future.put("endAt", "2098-12-26T00:00:00+08:00");
        var id = save(ADMIN, future, UUID.randomUUID().toString(), 201).get("id").asString();
        visibility(id, 1, true, 204);
        assertThat(admin.read(ADMIN + "/" + id).get("displayPhase").asString()).isEqualTo("SCHEDULED");
        var home = publicGet(HOME, 200);
        assertThat(home.get("items")).isEmpty();
        assertThat(home.get("nextChangeAt").asString()).isEqualTo("2098-12-24T16:00:00Z");
        publicGet(HOME + "/" + id, 404);

        jdbc.update("UPDATE operations_announcement SET start_at=DATE_SUB(UTC_TIMESTAMP(), INTERVAL 1 HOUR), "
                + "end_at=DATE_ADD(UTC_TIMESTAMP(), INTERVAL 1 HOUR) WHERE id=?", Long.parseLong(id));
        homeRedis.delete(CACHE_KEY); // 直接改库模拟时间推进，绕过了应用提交事件。
        home = publicGet(HOME, 200);
        assertThat(home.get("items")).hasSize(1);
        assertThat(home.get("nextChangeAt").isNull()).isFalse();
        assertThat(publicGet(HOME + "/" + id, 200).get("title").asString()).isEqualTo("试运营公告");
        jdbc.update("UPDATE operations_announcement SET end_at=DATE_SUB(UTC_TIMESTAMP(), INTERVAL 1 SECOND) WHERE id=?",
                Long.parseLong(id));
        homeRedis.delete(CACHE_KEY);
        assertThat(publicGet(HOME, 200).get("items")).isEmpty();
        publicGet(HOME + "/" + id, 404);
        assertThat(admin.read(ADMIN + "/" + id).get("displayPhase").asString()).isEqualTo("ENDED");
        assertThat(admin.read(ADMIN).at("/summary/published").asLong()).isOne();
        assertThat(admin.read(ADMIN).at("/summary/visible").asLong()).isZero();

        for (var patch : List.<Map<String, Object>>of(
                Map.of("title", " "), Map.of("title", "中".repeat(101)),
                Map.of("content", " "), Map.of("content", "🎱".repeat(20001)),
                Map.of("content", "<script>x</script>"), Map.of("content", "![图](https://example.org)"),
                Map.of("endAt", "2026-01-01T00:00:00+08:00"),
                Map.of("startAt", "2026-01-01 00:00:00"), Map.of("endAt", "2026-01-01T00:00:00"))) {
            var config = draft();
            config.putAll(patch);
            var error = save(ADMIN, config, UUID.randomUUID().toString(), 400);
            assertThat(error.at("/errors/0/field").isMissingNode()).isFalse();
        }
        var untrusted = draft();
        untrusted.put("status", "PUBLISHED");
        post(untrusted, 400);
        post(draft(), 400, "not-a-uuid");
        var edit = draft();
        save(ADMIN + "/" + id, edit, "edit", 400);
        edit.put("version", 1);
        edit.put("status", "PUBLISHED");
        save(ADMIN + "/" + id, edit, "edit", 400);
        var createWithVersion = draft();
        createWithVersion.put("version", 1);
        post(createWithVersion, 400);
    }

    @Test
    void protectsPageActionsAndOnlyBannerReadersSeeFixedDictionaries() throws Exception {
        var guest = new Browser();
        guest.write("GET", ADMIN, null, 401);
        publicGet(HOME, 200);
        admin.write("POST", "system/roles", Map.of("code", "NOTICE_VIEW", "name", "公告查看",
                "enabled", true, "grants", List.of(grant("banners", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("view-notice", 1, "NOTICE_VIEW"), 201);
        guest.login("view-notice", EMPLOYEE_PASSWORD, 200);
        guest.read(ADMIN);
        var viewerToken = guest.write("POST", "auth/login",
                Map.of("username", "view-notice", "password", EMPLOYEE_PASSWORD), 200).get("accessToken").asString();
        send(viewerToken, "POST", ADMIN, draft(), UUID.randomUUID().toString(), 403);
        guest.write("PUT", ADMIN + "/1/visibility", Map.of("version", 1, "enabled", true), 403);
        guest.write("DELETE", ADMIN + "/1?version=1", null, 403);

        var id = save(ADMIN, draft(), UUID.randomUUID().toString(), 201).get("id").asString();
        admin.write("POST", "system/roles", Map.of("code", "NOTICE_EDIT", "name", "公告编辑",
                "enabled", true, "grants", List.of(grant("banners", "ALL"), grant("banners.notice.edit", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("edit-notice", 1, "NOTICE_EDIT"), 201);
        guest.login("edit-notice", EMPLOYEE_PASSWORD, 200);
        guest.write("PUT", ADMIN + "/" + id + "/visibility", Map.of("version", 1, "enabled", true), 403);
        var edit = draft();
        edit.put("version", 1);
        edit.put("title", "编辑后的公告");
        guest.write("PUT", ADMIN + "/" + id, edit, 204);

        String query = "system/dicts?codes=" + String.join(",", SystemDictionaries.NOTICE_CODES);
        guest.login("view-notice", EMPLOYEE_PASSWORD, 200);
        var groups = guest.read(query);
        assertThat(groups.get("operations_notice_status").valueStream().map(item -> item.get("code").asString()))
                .containsExactlyInAnyOrderElementsOf(
                        Arrays.stream(Announcements.Status.values()).map(Enum::name).toList());
        assertThat(groups.get("operations_notice_display_phase").valueStream()
                .map(item -> item.get("code").asString()))
                .containsExactlyInAnyOrderElementsOf(
                        Arrays.stream(Announcements.Phase.values()).map(Enum::name).toList());
        assertThat(groups.at("/operations_notice_status/0/label").asString()).isEqualTo("待发布");
        assertThat(groups.at("/operations_notice_display_phase/0/label").asString()).isEqualTo("尚未发布");
        guest.write("GET", "system/dicts/manage", null, 403);
        guest.write("GET", query + ",trade_order_status", null, 403);

        admin.write("POST", "system/roles", Map.of("code", "NOTICE_DICT_ONLY", "name", "字典维护",
                "enabled", true, "grants", List.of(grant("dictionaries", "ALL"), grant("dictionaries.create", "ALL"),
                        grant("dictionaries.edit", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("dict-notice", 1, "NOTICE_DICT_ONLY"), 201);
        var editor = new Browser();
        editor.login("dict-notice", EMPLOYEE_PASSWORD, 200);
        for (String code : SystemDictionaries.NOTICE_CODES) {
            editor.write("GET", "system/dicts?codes=product_unit," + code + "&history=true", null, 403);
        }
        assertThat(editor.read("system/dicts/manage").toString()).doesNotContain("operations_notice_");
        editor.write("POST", "system/dicts/manage", Map.of("code", "operations_notice_status",
                "name", "自定义公告状态", "enabled", true), 409);
        var rename = Map.of("code", "PENDING", "label", "草稿", "enabled", true, "sortOrder", 10, "version", 1);
        editor.write("PUT", "system/dicts/manage/313/items/31301", rename, 404);
        admin.write("PUT", "system/dicts/manage/313/items/31301", rename, 200);
        assertThat(guest.read(query).at("/operations_notice_status/0/label").asString()).isEqualTo("草稿");
        admin.write("PUT", "system/dicts/manage/313", Map.of("code", "operations_notice_status",
                "name", "管理状态", "enabled", false, "version", 1), 409);

        var docs = publicGet("/v3/api-docs", 200);
        var schemas = docs.at("/components/schemas");
        assertThat(schemas.at("/AnnouncementSummary/properties/visible/type").asString()).isEqualTo("integer");
        assertThat(schemas.at("/AnnouncementCreated/properties").size()).isOne();
        var paths = docs.get("paths");
        for (String path : List.of("announcements", "announcements/{id}")) {
            assertThat(paths.get("/api/admin/v1/" + path).get("get").at("/responses/200/content").isMissingNode())
                    .isFalse();
            assertThat(paths.get("/api/admin/v1/" + path).get("get")
                    .at("/responses/403/content/application~1problem+json/schema/$ref").asString())
                    .endsWith("ProblemDetail");
        }
        assertThat(paths.get("/api/admin/v1/announcements/{id}/visibility").get("put").isMissingNode()).isFalse();
        assertThat(paths.get(HOME + "/{id}").at("/get/parameters/0/schema/type").asString()).isEqualTo("string");
    }

    private Map<String, Object> draft() {
        return new HashMap<>(Map.of("title", " 试运营公告 ", "content", "## 通知\n- 第一项",
                "startAt", "2026-01-01T00:00:00+08:00", "endAt", "2099-01-01T00:00:00+08:00"));
    }

    private void visibility(String id, long version, boolean enabled, int expected) throws Exception {
        admin.write("PUT", ADMIN + "/" + id + "/visibility", Map.of("version", version, "enabled", enabled), expected);
    }

    private JsonNode publicGet(String path, int expected) throws Exception {
        var response = client.send(HttpRequest.newBuilder(uri("").resolve(path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(path + response.body()).isEqualTo(expected);
        return json.readTree(response.body());
    }

    private JsonNode send(String bearer, String method, String path, Object body, String key, int expected)
            throws Exception {
        var builder = HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json");
        if (bearer != null) {
            builder.header("Authorization", "Bearer " + bearer);
        }
        if (key != null) {
            builder.header("Idempotency-Key", key);
        }
        builder.method(method, HttpRequest.BodyPublishers.ofString(
                body == null ? "" : json.writeValueAsString(body)));
        var response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(method + " " + path + " " + response.body()).isEqualTo(expected);
        return response.body().isBlank() ? null : json.readTree(response.body());
    }

    private JsonNode post(Map<String, Object> draft, int expected) throws Exception {
        return save(ADMIN, draft, UUID.randomUUID().toString(), expected);
    }

    private JsonNode post(Map<String, Object> draft, int expected, String key) throws Exception {
        return save(ADMIN, draft, key, expected);
    }

    private JsonNode save(String path, Map<String, Object> draft, String key, int expected) throws Exception {
        var request = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", key)
                .header("Authorization", "Bearer " + token)
                .method(path.equals(ADMIN) ? "POST" : "PUT", HttpRequest.BodyPublishers.ofString(json.writeValueAsString(draft)))
                .build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expected);
        return response.body().isBlank() ? null : json.readTree(response.body());
    }
}
