package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.integration.cos.BannerStorageSupport;
import com.rigour.mall.operations.api.Banners;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.operations.BannerCleanup;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;

/** 真实 HTTP、权限、文件归属、目录 SQL、事务和审计。仅拦截 COS 网络传输。 */
class BannerWorkflowTest extends BannerStorageSupport {
    private static final String HOME = "/api/mini/v1/home/banners";
    private static final String INTERVAL = "home/banner-interval";
    private static final String NUMBER = "ZS39741";
    private static final byte[] IMAGE = Base64.getDecoder().decode(
            "UklGRjoAAABXRUJQVlA4IC4AAACQAQCdASoEAAMAAUAmJaACdLoAA5gA/vtV4/+lwf/S4P/pcH/pcH8bss4bpAAA");
    private final Browser admin = new Browser();
    private final HttpClient client = HttpClient.newHttpClient();
    private String token;
    @Autowired Banners banners;
    @Autowired BannerCleanup cleanup;
    @MockitoSpyBean StaffPlatform staff;

    private static final String CACHE_KEY = "rigour:mall:cache:home:v1:banners";
    @Autowired StringRedisTemplate homeRedis;

    @BeforeEach
    void setup() throws Exception {
        homeRedis.delete(CACHE_KEY);
        jdbc.update("DELETE FROM operations_banner");
        jdbc.update("DELETE FROM sys_outbox_event WHERE event_type='BANNER_IMAGE_CLEANUP'");
        jdbc.update("DELETE FROM sys_file_object WHERE biz_domain='banner'");
        jdbc.update("UPDATE operations_home_setting SET banner_interval_sec=5, version=1, default_sales_threshold=27");
        token = admin.write("POST", "auth/login", Map.of("username", "developer", "password", BOOTSTRAP), 200)
                .get("accessToken").asString();
        admin.login("developer", BOOTSTRAP, 200);
    }

    @Test
    void publicationRevalidatesCatalogAndOwnershipAndPreservesOtherCards() throws Exception {
        jdbc.update("""
                INSERT INTO catalog_listing
                   (id,sale_product_no,channel_code,product_code,sku_code,display_title,sale_price,
                    status,sale_unit_mode,box_qty,case_pack_qty,description)
                VALUES (39741,?,'MINI_PROGRAM','CHECK-GOODS','CHECK-A','验证商品',10,'ON_SALE','SINGLE',1,1,'测试')
                """, NUMBER);
        assertThat(publicGet(HOME, 200).get("items")).isEmpty();
        assertThat(publicGet(HOME, 200).get("intervalSeconds").asInt()).isEqualTo(5);
        assertThat(admin.read("banners/targets/listings?categoryCode=CHECK").at("/items/0/saleProductNo").asString())
                .isEqualTo(NUMBER);
        var config = draft();
        config.put("targetType", "LISTING");
        config.put("categoryCode", "OTHER");
        config.put("saleProductNo", NUMBER);
        post(config, 400);
        config.put("categoryCode", "CHECK");
        var key = UUID.randomUUID().toString();
        var id = save("banners", config, key, 201).get("id").asString();
        save("banners", config, key, 409);
        String path = "banners/" + id;
        assertThat(admin.read(path).get("status").asString()).isEqualTo("PENDING");
        assertThat(admin.read(path).get("startAt").asString()).isEqualTo("2025-12-31T16:00:00Z");
        publicGet(HOME + "/" + id, 404);
        jdbc.update("UPDATE catalog_sku SET base_price=0 WHERE sku_code='CHECK-A'");
        visibility(id, 1, true, 409);
        jdbc.update("UPDATE catalog_sku SET base_price=10 WHERE sku_code='CHECK-A'");
        visibility(id, 1, true, 204);
        var card = publicGet(HOME, 200).at("/items/0");
        assertThat(homeRedis.getExpire(CACHE_KEY)).isBetween(0L, 30L);
        assertThat(card.get("id").asString()).isEqualTo(id);
        assertThat(card.toString()).doesNotContain("content", "fileId", "updatedBy", "imageKey");
        assertThat(publicGet(HOME + "/" + id, 200).at("/target/saleProductNo").asString()).isEqualTo(NUMBER);
        admin.write("DELETE", path + "?version=2", null, 409);
        config.put("version", 2);
        save(path, config, key, 409);
        jdbc.update("UPDATE catalog_listing SET status='OFF_SHELF' WHERE id=39741");
        publicGet(HOME + "/" + id, 404);
        assertThat(publicGet(HOME, 200).get("items")).isEmpty();
        jdbc.update("UPDATE catalog_listing SET status='ON_SALE' WHERE id=39741");
        jdbc.update("INSERT INTO catalog_category (id,code,name,status,published) VALUES(8282,'PARENT','父类','ENABLED',0)");
        jdbc.update("UPDATE catalog_category SET parent_code='PARENT' WHERE code='CHECK'");
        publicGet(HOME + "/" + id, 404);
        jdbc.update("UPDATE catalog_category SET published=1 WHERE id=8282");
        publicGet(HOME + "/" + id, 200);
        String second = post(draft(), 201).get("id").asString();
        visibility(second, 1, true, 204);
        assertThat(publicGet(HOME, 200).get("items")).hasSize(2);
        jdbc.update("UPDATE sys_file_object SET biz_id=? WHERE biz_id=?", second, id);
        publicGet(HOME + "/" + id, 404);
        jdbc.update("UPDATE sys_file_object SET biz_id=NULL WHERE id=(SELECT image_file_id FROM operations_banner WHERE id=?)", id);
        assertThat(publicGet(HOME, 200).at("/items/0/id").asString()).isEqualTo(second);
        publicGet(HOME + "/" + id, 404);
        visibility(id, 2, false, 204);
        assertThat(admin.read(path).get("status").asString()).isEqualTo("DISABLED");
        assertThat(admin.read("banners").at("/summary/visible").asInt()).isOne();
    }

    @Test
    void concurrentMovesAndEditsRejectStaleVersionsAcrossPages() throws Exception {
        var a = post(draft(), 201).get("id").asString();
        var b = post(draft(), 201).get("id").asString();
        var third = post(draft(), 201).get("id").asString();
        jdbc.update("UPDATE operations_banner SET sort_order=0");
        var page = admin.read("banners?page=2&size=1");
        assertThat(page.at("/items/0/previous/id").asString()).isEqualTo(a);
        assertThat(page.at("/items/0/next/id").asString()).isEqualTo(third);
        var up = Map.of("version", 1, "direction", "UP", "neighborId", a, "neighborVersion", 1);
        var down = Map.of("version", 1, "direction", "DOWN", "neighborId", b, "neighborVersion", 1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> admin.send("banners/" + b + "/position", "PUT", up).statusCode());
            var two = pool.submit(() -> admin.send("banners/" + a + "/position", "PUT", down).statusCode());
            assertThat(List.of(one.get(), two.get())).containsExactlyInAnyOrder(204, 409);
            assertThat(publicGet(HOME, 200).get("items")).isEmpty();
            assertThat(admin.read("banners").at("/items/0/id").asString()).isEqualTo(b);
            assertThat(admin.read(INTERVAL).get("version").asInt()).isOne();
            assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT sort_order) FROM operations_banner", Long.class))
                    .isEqualTo(3);
            var edit = draft();
            edit.put("version", 2);
            var first = pool.submit(() -> multipart("banners/" + a, edit, "edit").statusCode());
            var second = pool.submit(() -> multipart("banners/" + a, edit, "edit").statusCode());
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(204, 409);
            assertThat(activeFiles()).isEqualTo(3);
        }
    }

    @Test
    void compensatesRollbackAndRetriesCleanupWithoutRemovingTheLiveImage() throws Exception {
        failUpload = true;
        post(draft(), 502);
        assertThat(activeFiles()).isZero();
        failUpload = false;
        var id = post(draft(), 201).get("id").asString();
        var path = "banners/" + id;
        var original = admin.read(path).get("imageUrl").asString();
        var updated = draft();
        updated.put("version", 1);
        // 让短事务中的最后一步失败，核对业务和文件状态，而非只检查异常。
        doThrow(new IllegalStateException("模拟审计写入失败")).doCallRealMethod()
                .when(staff).record(any(), eq("首页 Banner"), eq("编辑并换图"), anyString(), eq(true));
        save(path, updated, "edit", 500);
        assertThat(activeFiles()).isOne();
        assertThat(admin.read(path).get("imageUrl").asString()).isEqualTo(original);
        failDelete = true;
        save(path, updated, "edit", 204);
        assertThat(activeFiles()).isEqualTo(2);
        assertThat(admin.read(path).get("imageUrl").asString()).isNotEqualTo(original);
        failDelete = false;
        jdbc.update("UPDATE sys_outbox_event SET next_retry_at=UTC_TIMESTAMP() WHERE status='PENDING' AND aggregate_id=?", id);
        cleanup.retry();
        assertThat(activeFiles()).isOne();
        admin.write("DELETE", path + "?version=2", null, 204);
        assertThat(activeFiles()).isZero();
        assertThat(admin.read("banners").get("items")).isEmpty();
        jdbc.update("UPDATE operations_home_setting SET deleted=1");
        try {
            assertThat(publicGet(HOME, 200).get("intervalSeconds").asInt()).isEqualTo(5);
        } finally {
            jdbc.update("UPDATE operations_home_setting SET deleted=0");
        }
    }

    @Test
    void waitsForUncertainCommitBeforeCompensation() throws Exception {
        try (var connection = jdbc.getDataSource().getConnection();
             var pool = Executors.newSingleThreadExecutor()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("""
                        INSERT INTO operations_banner(id,title,image_key,image_file_id,target_type,start_at,enabled)
                        VALUES(971,'事务待定','key971',972,'NONE',UTC_TIMESTAMP(),0)
                        """);
                var result = pool.submit(() -> banners.referenced(971, 972, "key971"));
                try {
                    Thread.sleep(250);
                    assertThat(result.isDone()).isFalse();
                } finally {
                    connection.commit();
                }
                assertThat(result.get(5, TimeUnit.SECONDS)).isTrue();
            }
        }
    }

    @Test
    void protectsPageAndActionsAndOnlyAllowsTwoAnonymousGets() throws Exception {
        var guest = new Browser();
        guest.write("GET", "banners", null, 401);
        publicGet(HOME + "/1/private", 401);
        admin.write("POST", "system/roles", Map.of("code", "BANNER_VIEW", "name", "轮播查看",
                "enabled", true, "grants", List.of(grant("banners", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("view-banner", 1, "BANNER_VIEW"), 201);
        guest.login("view-banner", EMPLOYEE_PASSWORD, 200);
        guest.read("banners");
        guest.write("GET", "banners/targets/categories", null, 403);
        guest.write("PUT", INTERVAL, Map.of("version", 1, "intervalSeconds", 3), 403);
        admin.write("POST", "system/roles", Map.of("code", "BANNER_EDIT", "name", "轮播编辑",
                "enabled", true, "grants", List.of(grant("banners", "ALL"), grant("banners.edit", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("edit-banner", 1, "BANNER_EDIT"), 201);
        guest.login("edit-banner", EMPLOYEE_PASSWORD, 200);
        guest.read("banners/targets/categories");
        guest.write("PUT", "banners/42/visibility", Map.of("version", 1, "enabled", true), 403);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM iam_audit WHERE action_name='操作失败'", Integer.class))
                .isGreaterThanOrEqualTo(3);
    }

    @Test
    void onlyBannerReadersSeeFixedDictionariesAndRenamesDoNotChangePublication() throws Exception {
        String query = "system/dicts?codes=" + String.join(",", SystemDictionaries.BANNER_CODES);
        String manage = "system/dicts/manage";
        var viewer = new Browser();
        viewer.write("GET", query, null, 401);
        admin.write("POST", "system/roles", Map.of("code", "BANNER_DICT_VIEW", "name", "轮播只读",
                "enabled", true, "grants", List.of(grant("banners", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("dict-banner", 1, "BANNER_DICT_VIEW"), 201);
        viewer.login("dict-banner", EMPLOYEE_PASSWORD, 200);
        var groups = viewer.read(query);
        assertThat(groups.get("operations_banner_status").valueStream().map(item -> item.get("code").asString()))
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(Banners.Status.values()).map(Enum::name).toList());
        assertThat(groups.get("operations_banner_display_phase").valueStream().map(item -> item.get("code").asString()))
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(Banners.Phase.values()).map(Enum::name).toList());
        assertThat(groups.get("operations_banner_target_type").valueStream().map(item -> item.get("code").asString()))
                .containsExactly("ALL_CATEGORIES", "CATEGORY", "LISTING");
        assertThat(groups.at("/operations_banner_status/0/label").asString()).isEqualTo("待上架");
        assertThat(groups.at("/operations_banner_display_phase/0/label").asString()).isEqualTo("尚未发布");
        viewer.write("GET", manage, null, 403);
        viewer.write("GET", query + ",trade_order_status", null, 403);

        admin.write("POST", "system/roles", Map.of("code", "DICT_ONLY", "name", "字典维护",
                "enabled", true, "grants", List.of(grant("dictionaries", "ALL"), grant("dictionaries.edit", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("dict-only", 1, "DICT_ONLY"), 201);
        var editor = new Browser();
        editor.login("dict-only", EMPLOYEE_PASSWORD, 200);
        for (String code : SystemDictionaries.BANNER_CODES) {
            editor.write("GET", "system/dicts?codes=product_unit," + code + "&history=true", null, 403);
        }
        assertThat(editor.read(manage).toString()).doesNotContain("operations_banner_");
        String items = manage + "/312/items";
        var rename = Map.of("code", "LISTING", "label", "商品详情", "enabled", true, "sortOrder", 5, "version", 1);
        editor.write("PUT", items + "/31203", rename, 404);
        // 模拟后端已升级而固定字典尚未初始化的窗口，不能人工抢占流程编码。
        jdbc.update("UPDATE sys_dict_type SET deleted=1 WHERE id=312");
        try {
            var conflict = admin.write("POST", manage, Map.of("code", "operations_banner_target_type",
                    "name", "自定义跳转", "enabled", true), 409);
            assertThat(conflict.get("code").asString()).isEqualTo("STATE_CONFLICT");
        } finally {
            jdbc.update("UPDATE sys_dict_type SET deleted=0 WHERE id=312");
        }
        admin.write("POST", items, Map.of("code", "URL", "label", "站外", "enabled", true, "sortOrder", 40), 409);
        admin.write("PUT", manage + "/310", Map.of("code", "operations_banner_status",
                "name", "管理状态", "enabled", false, "version", 1), 409);
        admin.write("PUT", manage + "/311/items/31103", Map.of("code", "ACTIVE",
                "label", "展示中", "enabled", false, "sortOrder", 30, "version", 1), 409);
        admin.write("PUT", items + "/31203", rename, 200);
        var first = viewer.read(query).at("/operations_banner_target_type/0");
        assertThat(first.get("code").asString()).isEqualTo("LISTING");
        assertThat(first.get("label").asString()).isEqualTo("商品详情");

        var id = post(draft(), 201).get("id").asString();
        visibility(id, 1, true, 204);
        admin.write("PUT", items + "/31201", Map.of("code", "ALL_CATEGORIES", "label", "分类入口",
                "enabled", true, "sortOrder", 10, "version", 1), 200);
        assertThat(viewer.read("banners/" + id).get("targetType").asString()).isEqualTo("ALL_CATEGORIES");
        var target = publicGet(HOME + "/" + id, 200).get("target");
        assertThat(target.get("type").asString()).isEqualTo("ALL_CATEGORIES");
        assertThat(target.get("buttonText").asString()).isEqualTo("浏览全部品类");
    }

    @Test
    void preservesHotSettingsAndRejectsUntrustedFields() throws Exception {
        for (Object invalid : List.of(0, 4, 10, 3.5)) {
            var error = admin.write("PUT", INTERVAL, Map.of("version", 1, "intervalSeconds", invalid), 400);
            assertThat(error.at("/errors/0/field").asString()).isEqualTo("intervalSeconds");
        }
        admin.write("PUT", INTERVAL, Map.of("version", 1, "intervalSeconds", 3), 204);
        admin.write("PUT", INTERVAL, Map.of("version", 1, "intervalSeconds", 5), 409);
        assertThat(publicGet(HOME, 200).get("intervalSeconds").asInt()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT default_sales_threshold FROM operations_home_setting", Integer.class))
                .isEqualTo(27);
        for (var field : List.of("enabled", "imageFileId", "imageKey", "targetUrl", "path")) {
            var config = draft();
            config.put(field, "injected");
            post(config, 400);
        }
        assertThat(activeFiles()).isZero();
        assertThat(admin.read("banners").get("items")).isEmpty();
        jdbc.update("UPDATE operations_home_setting SET deleted=1");
        try {
            assertThat(publicGet(HOME, 200).get("intervalSeconds").asInt()).isEqualTo(5);
        } finally {
            jdbc.update("UPDATE operations_home_setting SET deleted=0");
        }
    }

    @Test
    void excludesIncompleteLegacyAndRefreshesAtTheNextBoundary() throws Exception {
        jdbc.update("""
                INSERT INTO operations_banner(id,title,image_key,target_type,target_url,start_at,end_at)
                VALUES(99,'历史活动','legacy','NOTICE','legacy',UTC_TIMESTAMP(),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 1 DAY))
                """);
        assertThat(admin.read("banners/99").get("invalidReason").isNull()).isFalse();
        publicGet(HOME + "/99", 404);
        var future = draft();
        future.put("startAt", "2098-12-25T00:00:00+08:00");
        var id = post(future, 201).get("id").asString();
        visibility(id, 1, true, 204);
        var home = publicGet(HOME, 200);
        assertThat(home.get("items")).isEmpty();
        assertThat(home.get("nextChangeAt").asString()).isEqualTo("2098-12-24T16:00:00Z");
        publicGet(HOME + "/" + id, 404);
    }

    @Test
    void openApiHasDistinctBannerModels() throws Exception {
        var docs = publicGet("/v3/api-docs", 200);
        var schemas = docs.at("/components/schemas");
        assertThat(schemas.at("/BannerSummary/properties/visible/type").asString()).isEqualTo("integer");
        assertThat(schemas.at("/BannerCreated/properties").size()).isOne();
        var paths = docs.get("paths");
        for (String path : List.of("banners", "banners/{id}", "banners/targets/categories",
                "banners/targets/listings", INTERVAL)) {
            var get = paths.get("/api/admin/v1/" + path).get("get");
            assertThat(get.at("/responses/200/content").isMissingNode()).isFalse();
            assertThat(get.at("/responses/403/content/application~1problem+json/schema/$ref").asString())
                    .endsWith("ProblemDetail");
        }
        assertThat(paths.get(HOME + "/{id}").at("/get/parameters/0/schema/type").asString()).isEqualTo("string");
    }

    private Map<String, Object> draft() {
        return new HashMap<>(Map.of("title", " 试用活动 ", "content", "## 介绍\n- 第一项",
                "targetType", "ALL_CATEGORIES", "startAt", "2026-01-01T00:00:00+08:00",
                "endAt", "2099-01-01T00:00:00+08:00"));
    }

    private void visibility(String id, long version, boolean enabled, int expected) throws Exception {
        admin.write("PUT", "banners/" + id + "/visibility", Map.of("version", version, "enabled", enabled), expected);
    }

    private int activeFiles() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sys_file_object WHERE biz_domain='banner' AND deleted=0",
                Integer.class);
    }

    private JsonNode publicGet(String path, int expected) throws Exception {
        var response = client.send(HttpRequest.newBuilder(uri("").resolve(path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(path + response.body()).isEqualTo(expected);
        return json.readTree(response.body());
    }

    private JsonNode post(Map<String, Object> draft, int expected) throws Exception {
        return save("banners", draft, UUID.randomUUID().toString(), expected);
    }

    private JsonNode save(String path, Map<String, Object> draft, String key, int expected) throws Exception {
        var response = multipart(path, draft, key);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expected);
        return response.body().isBlank() ? null : json.readTree(response.body());
    }

    private HttpResponse<String> multipart(String path, Map<String, Object> draft, String key) throws Exception {
        var config = "--test\r\nContent-Disposition: form-data; name=\"config\"\r\n"
                + "Content-Type: application/json\r\n\r\n" + json.writeValueAsString(draft)
                + "\r\n--test\r\nContent-Disposition: form-data; name=\"image\"; filename=\"a.webp\"\r\n"
                + "Content-Type: image/webp\r\n\r\n";
        var body = HttpRequest.BodyPublishers.ofByteArrays(List.of(config.getBytes(StandardCharsets.UTF_8), IMAGE,
                "\r\n--test--\r\n".getBytes(StandardCharsets.US_ASCII)));
        var request = HttpRequest.newBuilder(uri(path)).header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key).header("Content-Type", "multipart/form-data; boundary=test")
                .method(path.equals("banners") ? "POST" : "PUT", body).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
