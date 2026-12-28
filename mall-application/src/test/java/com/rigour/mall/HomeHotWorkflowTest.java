package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.operations.api.HomeHot.Mode;
import com.rigour.mall.operations.api.HomeHot.Phase;
import com.rigour.mall.operations.api.HomeHot.Status;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.math.BigDecimal;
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

/** 真实 HTTP、权限、排期、模式切换、自动统计、事务和审计。 */
class HomeHotWorkflowTest extends AdminHttpTestSupport {
    private static final String ADMIN = "home/hot-manuals";
    private static final String MODE = "home/hot-mode";
    private static final String THRESHOLDS = "home/hot-thresholds";
    private static final String HOME = "/api/mini/v1/home/hot-products";
    private final Browser admin = new Browser();
    private final HttpClient client = HttpClient.newHttpClient();
    private String token;

    private static final String CACHE_KEY = "rigour:mall:cache:home:v1:sales";
    @Autowired StringRedisTemplate homeRedis;

    @BeforeEach
    void setup() throws Exception {
        homeRedis.delete(CACHE_KEY);
        jdbc.update("DELETE FROM operations_hot_recommendation");
        jdbc.update("UPDATE operations_home_setting SET hot_recommend_mode='AUTO', default_sales_threshold=0, version=1 "
                + "WHERE deleted=0");
        jdbc.update("DELETE FROM trade_order_item WHERE id BETWEEN 88101 AND 88199");
        jdbc.update("DELETE FROM trade_order WHERE id BETWEEN 88101 AND 88199");
        jdbc.update("DELETE FROM contract_order_agreement WHERE id BETWEEN 88101 AND 88199");
        jdbc.update("DELETE FROM contract_template_version WHERE id BETWEEN 88101 AND 88199");
        jdbc.update("DELETE FROM finance_receivable WHERE id BETWEEN 88101 AND 88199");
        jdbc.update("DELETE FROM catalog_listing_image WHERE id BETWEEN 88101 AND 88199");
        jdbc.update("DELETE FROM catalog_listing WHERE id BETWEEN 88101 AND 88199");
        jdbc.update("DELETE FROM catalog_sku WHERE id BETWEEN 88101 AND 88199");
        jdbc.update("DELETE FROM catalog_spu WHERE id BETWEEN 88101 AND 88199");
        jdbc.update("DELETE FROM identity_user WHERE id=88101");
        jdbc.update("""
                INSERT INTO identity_user (id,user_no,display_name)
                VALUES (88101,'QA-HOT-BUYER','热销买家')
                """);
        jdbc.update("""
                INSERT INTO catalog_spu (id, code, name, category_code, master_status)
                VALUES (88101,'HOT-GOODS-A','热销甲','CHECK','ACTIVE'),
                       (88102,'HOT-GOODS-B','热销乙','CHECK','ACTIVE')
                """);
        jdbc.update("""
                INSERT INTO catalog_sku (id, product_code, sku_code, spec_summary, base_price, pieces_per_box)
                VALUES (88101,'HOT-GOODS-A','HOT-A1','标准装',10,12),
                       (88102,'HOT-GOODS-A','HOT-A2','礼盒装',20,10),
                       (88103,'HOT-GOODS-B','HOT-B1','标准装',30,12)
                """);
        jdbc.update("""
                INSERT INTO catalog_listing
                   (id,sale_product_no,channel_code,product_code,sku_code,display_title,sale_price,
                    status,sale_unit_mode,box_qty,case_pack_qty,description)
                VALUES (88101,'ZS88101','MINI_PROGRAM','HOT-GOODS-A','HOT-A1','热销甲',10,'ON_SALE','SINGLE',1,1,'测试'),
                       (88102,'ZS88102','MINI_PROGRAM','HOT-GOODS-A','HOT-A2','热销甲礼盒',20,'ON_SALE','CASE',2,2,'测试'),
                       (88103,'ZS88103','MINI_PROGRAM','HOT-GOODS-B','HOT-B1','热销乙',30,'ON_SALE','SINGLE',1,1,'测试')
                """);
        jdbc.update("""
                INSERT INTO catalog_listing_image
                    (id,sale_product_no,file_ref,sort_order,is_cover,created_by,updated_by)
                VALUES (88101,'ZS88101',JSON_OBJECT('file_key','hot/cover.webp','url',''),0,1,1,1)
                """);
        token = admin.write("POST", "auth/login", Map.of("username", "developer", "password", BOOTSTRAP), 200)
                .get("accessToken").asString();
        admin.login("developer", BOOTSTRAP, 200);
    }

    @Test
    void modeSwitchingKeepsBothConfigurationsAndRejectsUntrustedInput() throws Exception {
        var initial = admin.read(MODE);
        assertThat(initial.get("mode").asString()).isEqualTo("AUTO");
        assertThat(initial.get("defaultThreshold").asInt()).isZero();
        assertThat(initial.get("version").asLong()).isOne();
        var home = publicHome(200);
        assertThat(home.get("mode").asString()).isEqualTo("AUTO");
        assertThat(home.get("items")).isEmpty();
        assertThat(home.get("nextChangeAt").isNull()).isTrue();

        admin.write("PUT", MODE, Map.of("version", 1, "mode", "MANUAL"), 204);
        assertThat(admin.read(MODE).get("version").asLong()).isEqualTo(2);
        assertThat(publicHome(200).get("mode").asString()).isEqualTo("MANUAL");
        admin.write("PUT", MODE, Map.of("version", 1, "mode", "AUTO"), 409);
        admin.write("PUT", MODE, Map.of("version", 2, "mode", "MANUAL"), 204);
        assertThat(admin.read(MODE).get("version").asLong()).isEqualTo(2);
        for (Object body : List.of(
                Map.of("version", 2, "mode", "HYBRID"),
                Map.of("version", 2, "mode", "AUTO", "enabled", true),
                Map.of("mode", "AUTO"),
                Map.of("version", 2))) {
            admin.write("PUT", MODE, body, 400);
        }
        admin.write("PUT", MODE, Map.of("version", 2, "mode", "AUTO"), 204);
        assertThat(admin.read(MODE).get("mode").asString()).isEqualTo("AUTO");
        assertThat(admin.read(MODE).get("version").asLong()).isEqualTo(3);
    }

    @Test
    void autoModeCountsDistinctPaidOrdersAndAppliesPerProductThreshold() throws Exception {
        seedOrders();
        var thresholds = admin.read(THRESHOLDS);
        assertThat(thresholds.get("mode").asString()).isEqualTo("AUTO");
        assertThat(thresholds.get("defaultThreshold").asInt()).isZero();
        var items = thresholds.get("items");
        assertThat(items).hasSize(3);
        assertThat(items.get(0).get("saleProductNo").asString()).isEqualTo("ZS88101");
        assertThat(items.get(0).get("orderCount").asLong()).isEqualTo(2);
        assertThat(items.get(0).get("threshold").asInt()).isZero();
        assertThat(items.get(0).get("eligible").asBoolean()).isTrue();
        assertThat(items.get(0).get("categoryCode").asString()).isEqualTo("CHECK");
        assertThat(items.get(0).get("categoryName").asString()).isEqualTo("验证品类");
        assertThat(items.get(0).get("name").asString()).isEqualTo("热销甲");
        assertPrice(items.get(0).get("priceFrom"), "10");
        assertThat(items.get(1).get("saleProductNo").asString()).isEqualTo("ZS88102");
        assertThat(items.get(1).get("orderCount").asLong()).isOne();
        assertPrice(items.get(1).get("priceFrom"), "40");
        assertThat(items.get(2).get("saleProductNo").asString()).isEqualTo("ZS88103");
        assertThat(items.get(2).get("orderCount").asLong()).isOne();
        assertPrice(items.get(2).get("priceFrom"), "30");

        var home = publicHome(200);
        assertThat(homeRedis.getExpire(CACHE_KEY)).isBetween(0L, 300L);
        assertThat(home.get("nextChangeAt").isNull()).isTrue();
        assertThat(home.get("items")).hasSize(3);
        assertThat(home.at("/items/0/saleProductNo").asString()).isEqualTo("ZS88101");
        assertThat(home.at("/items/0/rowNo").asInt()).isOne();
        assertThat(home.at("/items/0/position").asInt()).isOne();
        assertThat(home.at("/items/1/saleProductNo").asString()).isEqualTo("ZS88102");
        assertThat(home.at("/items/1/rowNo").asInt()).isOne();
        assertThat(home.at("/items/1/position").asInt()).isEqualTo(2);
        assertThat(home.at("/items/2/saleProductNo").asString()).isEqualTo("ZS88103");
        assertThat(home.at("/items/2/rowNo").asInt()).isEqualTo(2);
        assertThat(home.at("/items/2/position").asInt()).isOne();
        assertThat(home.at("/items/0").toString()).doesNotContain("orderCount", "threshold", "version");

        admin.write("PUT", THRESHOLDS + "/ZS88101", Map.of("threshold", 2), 204);
        var saved = admin.read(THRESHOLDS).get("items");
        assertThat(saved.get(0).get("saleProductNo").asString()).isEqualTo("ZS88101");
        assertThat(saved.get(0).get("threshold").asInt()).isEqualTo(2);
        assertThat(saved.get(0).get("eligible").asBoolean()).isFalse();
        assertThat(saved.get(0).get("version").asLong()).isOne();
        assertThat(publicHome(200).get("items")).hasSize(2);
        assertThat(publicHome(200).at("/items/0/saleProductNo").asString()).isEqualTo("ZS88102");
        assertThat(publicHome(200).at("/items/1/saleProductNo").asString()).isEqualTo("ZS88103");

        admin.write("PUT", THRESHOLDS + "/ZS88101", Map.of("threshold", 1, "version", 1), 204);
        var updated = admin.read(THRESHOLDS).get("items");
        assertThat(updated.get(0).get("saleProductNo").asString()).isEqualTo("ZS88101");
        assertThat(updated.get(0).get("threshold").asInt()).isOne();
        assertThat(updated.get(0).get("eligible").asBoolean()).isTrue();
        assertThat(updated.get(0).get("version").asLong()).isEqualTo(2);
        assertThat(publicHome(200).get("items")).hasSize(3);

        admin.write("PUT", THRESHOLDS + "/ZS88101", Map.of("threshold", 1, "version", 1), 409);
        admin.write("PUT", THRESHOLDS + "/ZS88101", Map.of("threshold", 1), 409);
        admin.write("PUT", THRESHOLDS + "/ZS88101", Map.of("threshold", 1, "version", 2, "enabled", true), 400);
        admin.write("PUT", THRESHOLDS + "/ZS88101", Map.of("threshold", -1), 400);
        admin.write("PUT", THRESHOLDS + "/ZS88101", Map.of("threshold", 1.5), 400);
        var unknown = admin.write("PUT", THRESHOLDS + "/ZS99999", Map.of("threshold", 1), 400);
        assertThat(unknown.at("/errors/0/field").asString()).isEqualTo("saleProductNo");
    }

    @Test
    void manualLifecycleEnforcesScheduleIdempotencyAndOverlapRules() throws Exception {
        admin.write("PUT", MODE, Map.of("version", 1, "mode", "MANUAL"), 204);
        var key = UUID.randomUUID().toString();
        var created = postManual(token, manual("ZS88101", 1, 1, ACTIVE_START, ACTIVE_END), key, 201);
        String a = created.get("id").asString();
        postManual(token, manual("ZS88101", 1, 1, ACTIVE_START, ACTIVE_END), key, 409);
        postManual(token, manual("ZS88101", 1, 1, ACTIVE_START, ACTIVE_END), "not-a-uuid", 400);

        var detail = admin.read(ADMIN + "/" + a);
        assertThat(detail.get("status").asString()).isEqualTo("PENDING");
        assertThat(detail.get("displayPhase").asString()).isEqualTo("PENDING");
        assertThat(detail.get("visible").asBoolean()).isFalse();
        assertThat(detail.get("version").asLong()).isOne();
        assertThat(detail.get("saleProductNo").asString()).isEqualTo("ZS88101");
        assertThat(detail.get("categoryCode").asString()).isEqualTo("CHECK");
        assertThat(detail.get("productName").asString()).isEqualTo("热销甲");
        assertPrice(detail.get("priceFrom"), "10");
        assertThat(detail.get("startAt").asString()).isEqualTo("2020-01-01T00:00:00Z");
        assertThat(detail.get("endAt").asString()).isEqualTo("2099-01-01T00:00:00Z");
        assertThat(detail.get("rowNo").asInt()).isOne();
        assertThat(detail.get("position").asInt()).isOne();
        assertThat(detail.get("invalidReason").isNull()).isTrue();

        var page = admin.read(ADMIN);
        assertThat(page.get("total").asLong()).isOne();
        assertThat(page.get("summary").get("total").asLong()).isOne();
        assertThat(page.get("summary").get("pending").asLong()).isOne();
        assertThat(page.get("summary").get("enabled").asLong()).isZero();
        assertThat(page.get("nextChangeAt").isNull()).isTrue();
        assertThat(page.at("/items/0/id").asString()).isEqualTo(a);
        assertThat(publicHome(200).get("items")).isEmpty();

        var edit = manual("ZS88101", 1, 2, ACTIVE_START, ACTIVE_END);
        edit.put("version", 1);
        admin.write("PUT", ADMIN + "/" + a, edit, 204);
        assertThat(admin.read(ADMIN + "/" + a).get("version").asLong()).isEqualTo(2);
        assertThat(admin.read(ADMIN + "/" + a).get("position").asInt()).isEqualTo(2);
        var noVersion = manual("ZS88101", 1, 2, ACTIVE_START, ACTIVE_END);
        var missingVersion = admin.write("PUT", ADMIN + "/" + a, noVersion, 400);
        assertThat(missingVersion.at("/errors/0/field").asString()).isEqualTo("version");
        edit.put("version", 1);
        admin.write("PUT", ADMIN + "/" + a, edit, 409);
        edit.put("version", 2);
        edit.put("status", "ENABLED");
        admin.write("PUT", ADMIN + "/" + a, edit, 400);

        visibility(a, 1, true, 409);
        visibility(a, 2, true, 204);
        detail = admin.read(ADMIN + "/" + a);
        assertThat(detail.get("status").asString()).isEqualTo("ENABLED");
        assertThat(detail.get("displayPhase").asString()).isEqualTo("ACTIVE");
        assertThat(detail.get("visible").asBoolean()).isTrue();
        assertThat(detail.get("firstEnabledAt").isNull()).isFalse();
        assertThat(detail.get("version").asLong()).isEqualTo(3);
        visibility(a, 3, true, 409);
        var home = publicHome(200);
        assertThat(home.get("items")).hasSize(1);
        assertThat(home.at("/items/0/saleProductNo").asString()).isEqualTo("ZS88101");
        assertThat(home.at("/items/0/rowNo").asInt()).isOne();
        assertThat(home.at("/items/0/position").asInt()).isEqualTo(2);
        assertThat(home.get("nextChangeAt").asString()).isEqualTo("2099-01-01T00:00:00Z");

        // 切换模式只改当前生效配置，手动列表与生效状态保留。
        admin.write("PUT", MODE, Map.of("version", 2, "mode", "AUTO"), 204);
        assertThat(admin.read(MODE).get("version").asLong()).isEqualTo(3);
        assertThat(admin.read(ADMIN).get("total").asLong()).isOne();
        assertThat(admin.read(ADMIN).at("/items/0/status").asString()).isEqualTo("ENABLED");
        assertThat(publicHome(200).get("mode").asString()).isEqualTo("AUTO");
        assertThat(publicHome(200).get("items")).isEmpty();
        admin.write("PUT", MODE, Map.of("version", 3, "mode", "MANUAL"), 204);
        assertThat(publicHome(200).get("mode").asString()).isEqualTo("MANUAL");
        assertThat(publicHome(200).get("items")).hasSize(1);

        // 重叠排期：同排位、同商品/同 SPU 均不能同时生效。
        String b = postManual(token, manual("ZS88102", 1, 2, ACTIVE_START, ACTIVE_END),
                UUID.randomUUID().toString(), 201).get("id").asString();
        visibility(b, 1, true, 409);
        edit = manual("ZS88102", 2, 1, ACTIVE_START, ACTIVE_END);
        edit.put("version", 1);
        admin.write("PUT", ADMIN + "/" + b, edit, 204);
        visibility(b, 2, true, 409);
        edit = manual("ZS88103", 2, 1, ACTIVE_START, ACTIVE_END);
        edit.put("version", 2);
        admin.write("PUT", ADMIN + "/" + b, edit, 204);
        visibility(b, 3, true, 204);
        home = publicHome(200);
        assertThat(home.get("items")).hasSize(2);
        assertThat(home.at("/items/0/saleProductNo").asString()).isEqualTo("ZS88101");
        assertThat(home.at("/items/1/saleProductNo").asString()).isEqualTo("ZS88103");
        assertThat(home.at("/items/1/rowNo").asInt()).isEqualTo(2);

        var locked = manual("ZS88103", 2, 1, ACTIVE_START, ACTIVE_END);
        locked.put("version", 4);
        admin.write("PUT", ADMIN + "/" + b, locked, 409);
        admin.write("DELETE", ADMIN + "/" + b + "?version=4", null, 409);
        visibility(a, 3, false, 204);
        detail = admin.read(ADMIN + "/" + a);
        assertThat(detail.get("status").asString()).isEqualTo("DISABLED");
        assertThat(detail.get("displayPhase").asString()).isEqualTo("DISABLED");
        assertThat(detail.get("firstEnabledAt").isNull()).isFalse();
        assertThat(detail.get("version").asLong()).isEqualTo(4);
        assertThat(publicHome(200).get("items")).hasSize(1);
        admin.write("DELETE", ADMIN + "/" + a + "?version=3", null, 409);
        admin.write("DELETE", ADMIN + "/" + a + "?version=4", null, 204);
        admin.write("GET", ADMIN + "/" + a, null, 404);
        admin.write("DELETE", ADMIN + "/" + a + "?version=4", null, 404);
        visibility(b, 4, false, 204);
        admin.write("DELETE", ADMIN + "/" + b + "?version=5", null, 204);

        // 未来排期进入 SCHEDULED，不计入当前可见，但影响下次变更时间。
        String c = postManual(token, manual("ZS88101", 3, 1, "2098-12-25T00:00:00+08:00",
                "2098-12-26T00:00:00+08:00"), UUID.randomUUID().toString(), 201).get("id").asString();
        visibility(c, 1, true, 204);
        detail = admin.read(ADMIN + "/" + c);
        assertThat(detail.get("displayPhase").asString()).isEqualTo("SCHEDULED");
        assertThat(detail.get("visible").asBoolean()).isFalse();
        home = publicHome(200);
        assertThat(home.get("items")).isEmpty();
        assertThat(home.get("nextChangeAt").asString()).isEqualTo("2098-12-24T16:00:00Z");

        // 生效后商品下架展示为 INVALID，公开接口同步隐藏；恢复上架后重新可见。
        String d = postManual(token, manual("ZS88102", 1, 1, ACTIVE_START, "2098-01-01T08:00:00+08:00"),
                UUID.randomUUID().toString(), 201).get("id").asString();
        visibility(d, 1, true, 204);
        assertThat(publicHome(200).get("items")).hasSize(1);
        jdbc.update("UPDATE catalog_listing SET status='OFF_SHELF' WHERE id=88102");
        detail = admin.read(ADMIN + "/" + d);
        assertThat(detail.get("displayPhase").asString()).isEqualTo("INVALID");
        assertThat(detail.get("visible").asBoolean()).isFalse();
        assertThat(detail.get("invalidReason").isNull()).isFalse();
        assertThat(publicHome(200).get("items")).isEmpty();
        jdbc.update("UPDATE catalog_listing SET status='ON_SALE' WHERE id=88102");
        assertThat(admin.read(ADMIN + "/" + d).get("displayPhase").asString()).isEqualTo("ACTIVE");
        assertThat(publicHome(200).get("items")).hasSize(1);
        visibility(d, 2, false, 204);
        admin.write("DELETE", ADMIN + "/" + d + "?version=3", null, 204);
        visibility(c, 2, false, 204);
        admin.write("DELETE", ADMIN + "/" + c + "?version=3", null, 204);
        assertThat(admin.read(ADMIN).get("total").asLong()).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM iam_audit WHERE area='首页热销' AND result='SUCCESS'", Integer.class))
                .isGreaterThanOrEqualTo(12);
    }

    @Test
    void manualValidationRejectsInvalidFieldsAndUntrustedInput() throws Exception {
        for (var patch : List.<Map<String, Object>>of(
                Map.of("startAt", ""), Map.of("startAt", "2026-01-01 00:00:00"),
                Map.of("startAt", "2026-13-01T00:00:00+08:00"))) {
            var body = manual("ZS88101", 1, 1, ACTIVE_START, ACTIVE_END);
            body.putAll(patch);
            var error = postManual(token, body, UUID.randomUUID().toString(), 400);
            assertThat(error.at("/errors/0/field").asString()).isEqualTo("startAt");
        }
        var reversed = manual("ZS88101", 1, 1, ACTIVE_START, ACTIVE_START);
        assertThat(postManual(token, reversed, UUID.randomUUID().toString(), 400).at("/errors/0/field").asString())
                .isEqualTo("endAt");
        var badPosition = manual("ZS88101", 1, 3, ACTIVE_START, ACTIVE_END);
        assertThat(postManual(token, badPosition, UUID.randomUUID().toString(), 400)
                .at("/errors/0/field").asString()).isEqualTo("position");
        var badRow = manual("ZS88101", 0, 1, ACTIVE_START, ACTIVE_END);
        assertThat(postManual(token, badRow, UUID.randomUUID().toString(), 400).at("/errors/0/field").asString())
                .isEqualTo("rowNo");
        var unknown = manual("ZS99999", 1, 1, ACTIVE_START, ACTIVE_END);
        assertThat(postManual(token, unknown, UUID.randomUUID().toString(), 400).at("/errors/0/field").asString())
                .isEqualTo("saleProductNo");
        var withVersion = manual("ZS88101", 1, 1, ACTIVE_START, ACTIVE_END);
        withVersion.put("version", 1);
        assertThat(postManual(token, withVersion, UUID.randomUUID().toString(), 400)
                .at("/errors/0/field").asString()).isEqualTo("version");
        var injected = manual("ZS88101", 1, 1, ACTIVE_START, ACTIVE_END);
        injected.put("status", "ENABLED");
        postManual(token, injected, UUID.randomUUID().toString(), 400);
        var injectedRow = manual("ZS88101", 1, 1, ACTIVE_START, ACTIVE_END);
        injectedRow.put("enabled", true);
        postManual(token, injectedRow, UUID.randomUUID().toString(), 400);
        assertThat(admin.read(ADMIN).get("total").asLong()).isZero();
    }

    @Test
    void protectsPageActionsAndOnlyBannerReadersSeeFixedDictionaries() throws Exception {
        var guest = new Browser();
        guest.write("GET", MODE, null, 401);
        publicHome(200);
        String draftId = postManual(token, manual("ZS88101", 1, 1, ACTIVE_START, ACTIVE_END),
                UUID.randomUUID().toString(), 201).get("id").asString();

        admin.write("POST", "system/roles", Map.of("code", "HOT_VIEW", "name", "热销查看",
                "enabled", true, "grants", List.of(grant("banners", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("hot-view", 1, "HOT_VIEW"), 201);
        var viewerToken = guest.write("POST", "auth/login",
                Map.of("username", "hot-view", "password", EMPLOYEE_PASSWORD), 200).get("accessToken").asString();
        guest.login("hot-view", EMPLOYEE_PASSWORD, 200);
        guest.read(MODE);
        guest.read(THRESHOLDS);
        guest.read(ADMIN);
        guest.read(ADMIN + "/" + draftId);
        send(viewerToken, "GET", "home/targets/categories", null, null, 403);
        send(viewerToken, "PUT", MODE, Map.of("version", 1, "mode", "MANUAL"), null, 403);
        send(viewerToken, "PUT", THRESHOLDS + "/ZS88101", Map.of("threshold", 1), null, 403);
        send(viewerToken, "POST", ADMIN, manual("ZS88101", 1, 1, ACTIVE_START, ACTIVE_END),
                UUID.randomUUID().toString(), 403);
        send(viewerToken, "PUT", ADMIN + "/" + draftId + "/visibility", Map.of("version", 1, "enabled", true),
                null, 403);
        send(viewerToken, "DELETE", ADMIN + "/" + draftId + "?version=1", null, null, 403);

        admin.write("POST", "system/roles", Map.of("code", "HOT_CREATE", "name", "热销新增",
                "enabled", true, "grants", List.of(grant("banners", "ALL"), grant("banners.hot.create", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("hot-create", 1, "HOT_CREATE"), 201);
        var creatorToken = admin.write("POST", "auth/login",
                Map.of("username", "hot-create", "password", EMPLOYEE_PASSWORD), 200).get("accessToken").asString();
        var categories = send(creatorToken, "GET", "home/targets/categories", null, null, 200);
        assertThat(categories.valueStream().map(item -> item.get("categoryCode").asString()).toList())
                .contains("CHECK");
        assertThat(send(creatorToken, "GET", "home/targets/listings?categoryCode=CHECK", null, null, 200)
                .get("items").toString()).contains("ZS88101");
        String createdId = send(creatorToken, "POST", ADMIN, manual("ZS88103", 1, 1, ACTIVE_START, ACTIVE_END),
                UUID.randomUUID().toString(), 201).get("id").asString();
        send(creatorToken, "PUT", ADMIN + "/" + createdId + "/visibility", Map.of("version", 1, "enabled", true),
                null, 403);
        var creatorEdit = manual("ZS88103", 1, 2, ACTIVE_START, ACTIVE_END);
        creatorEdit.put("version", 1);
        send(creatorToken, "PUT", ADMIN + "/" + createdId, creatorEdit, null, 403);
        send(creatorToken, "DELETE", ADMIN + "/" + createdId + "?version=1", null, null, 403);

        admin.write("POST", "system/roles", Map.of("code", "HOT_EDIT", "name", "热销编辑",
                "enabled", true, "grants", List.of(grant("banners", "ALL"), grant("banners.hot.edit", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("hot-edit", 1, "HOT_EDIT"), 201);
        var editorToken = admin.write("POST", "auth/login",
                Map.of("username", "hot-edit", "password", EMPLOYEE_PASSWORD), 200).get("accessToken").asString();
        send(editorToken, "GET", "home/targets/listings?categoryCode=CHECK", null, null, 200);
        var editorEdit = manual("ZS88103", 1, 2, ACTIVE_START, ACTIVE_END);
        editorEdit.put("version", 1);
        send(editorToken, "PUT", ADMIN + "/" + createdId, editorEdit, null, 204);
        send(editorToken, "PUT", ADMIN + "/" + createdId + "/visibility", Map.of("version", 2, "enabled", true),
                null, 403);
        send(editorToken, "PUT", MODE, Map.of("version", 1, "mode", "MANUAL"), null, 403);

        String query = "system/dicts?codes=" + String.join(",", SystemDictionaries.HOT_CODES);
        var groups = guest.read(query);
        assertThat(groups.get("operations_hot_mode").valueStream().map(item -> item.get("code").asString()))
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(Mode.values()).map(Enum::name).toList());
        assertThat(groups.get("operations_hot_status").valueStream().map(item -> item.get("code").asString()))
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(Status.values()).map(Enum::name).toList());
        assertThat(groups.get("operations_hot_display_phase").valueStream().map(item -> item.get("code").asString()))
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(Phase.values()).map(Enum::name).toList());
        assertThat(groups.at("/operations_hot_mode/0/label").asString()).isEqualTo("按成交订单数推荐");
        assertThat(groups.at("/operations_hot_status/0/label").asString()).isEqualTo("待生效");
        assertThat(groups.at("/operations_hot_display_phase/0/label").asString()).isEqualTo("尚未生效");
        guest.write("GET", "system/dicts/manage", null, 403);
        guest.write("GET", query + ",trade_order_status", null, 403);

        admin.write("POST", "system/roles", Map.of("code", "HOT_DICT_ONLY", "name", "字典维护",
                "enabled", true, "grants", List.of(grant("dictionaries", "ALL"), grant("dictionaries.create", "ALL"),
                        grant("dictionaries.edit", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("hot-dict", 1, "HOT_DICT_ONLY"), 201);
        var editor = new Browser();
        editor.login("hot-dict", EMPLOYEE_PASSWORD, 200);
        for (String code : SystemDictionaries.HOT_CODES) {
            editor.write("GET", "system/dicts?codes=product_unit," + code + "&history=true", null, 403);
        }
        assertThat(editor.read("system/dicts/manage").toString()).doesNotContain("operations_hot_");
        editor.write("POST", "system/dicts/manage", Map.of("code", "operations_hot_mode",
                "name", "自定义热销模式", "enabled", true), 409);
        editor.write("PUT", "system/dicts/manage/315", Map.of("code", "operations_hot_mode",
                "name", "热销模式", "enabled", false, "version", 1), 404);
        admin.write("PUT", "system/dicts/manage/315", Map.of("code", "operations_hot_mode",
                "name", "热销模式", "enabled", false, "version", 1), 409);
        var rename = Map.of("code", "AUTO", "label", "自动推荐", "enabled", true, "sortOrder", 10, "version", 1);
        editor.write("PUT", "system/dicts/manage/315/items/31501", rename, 404);
        admin.write("PUT", "system/dicts/manage/315/items/31501", rename, 200);
        assertThat(guest.read(query).at("/operations_hot_mode/0/label").asString()).isEqualTo("自动推荐");
        admin.write("PUT", "system/dicts/manage/316/items/31602", Map.of("code", "ENABLED",
                "label", "已生效", "enabled", false, "sortOrder", 20, "version", 1), 409);
        admin.write("POST", "system/dicts/manage/315/items", Map.of("code", "HYBRID",
                "label", "混合", "enabled", true, "sortOrder", 30), 409);

        var docs = publicGet("/v3/api-docs", 200);
        var paths = docs.get("paths");
        for (String path : List.of(MODE, THRESHOLDS, ADMIN, "home/targets/categories", "home/targets/listings")) {
            var get = paths.get("/api/admin/v1/" + path).get("get");
            assertThat(get.at("/responses/200/content").isMissingNode()).isFalse();
            assertThat(get.at("/responses/403/content/application~1problem+json/schema/$ref").asString())
                    .endsWith("ProblemDetail");
        }
        for (String path : List.of(MODE, THRESHOLDS + "/{saleProductNo}", ADMIN + "/{id}",
                ADMIN + "/{id}/visibility")) {
            assertThat(paths.get("/api/admin/v1/" + path).get("put").isMissingNode()).isFalse();
        }
        assertThat(paths.get("/api/admin/v1/" + ADMIN).get("post").isMissingNode()).isFalse();
        assertThat(paths.get("/api/admin/v1/" + ADMIN + "/{id}").get("delete").isMissingNode()).isFalse();
        assertThat(paths.get(HOME).get("get").isMissingNode()).isFalse();
        var schemas = docs.at("/components/schemas");
        assertThat(schemas.get("HomeHotManualRow").isMissingNode()).isFalse();
        assertThat(schemas.get("HomeHotCard").isMissingNode()).isFalse();
        assertThat(schemas.at("/HomeHotManualCreated/properties").size()).isOne();
    }

    private static final String ACTIVE_START = "2020-01-01T08:00:00+08:00";
    private static final String ACTIVE_END = "2099-01-01T08:00:00+08:00";

    private void seedOrders() {
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,
                    discount_amount,payable_amount,status,created_at,paid_at)
                VALUES (88101,'DD88101','PERSONAL','CASH','QA-HOT-BUYER',NULL,50,0,50,'TO_SHIP',
                        '2026-12-01 01:00:00','2026-12-01 01:01:00'),
                       (88102,'DD88102','PERSONAL','CASH','QA-HOT-BUYER',NULL,10,0,10,'TO_SHIP',
                        '2026-12-01 02:00:00','2026-12-01 02:01:00'),
                       (88103,'DD88103','PERSONAL','CASH','QA-HOT-BUYER',NULL,10,0,10,'PENDING_PAY',
                        '2026-12-01 03:00:00',NULL),
                       (88104,'DD88104','CLUB','CREDIT','QA-HOT-BUYER','QA-CLUB',100,0,100,'TO_SHIP',
                        '2026-12-01 04:00:00',NULL),
                       (88105,'DD88105','CLUB','CREDIT','QA-HOT-BUYER','QA-CLUB',100,0,100,'TO_SHIP',
                        '2026-12-01 05:00:00',NULL),
                       (88106,'DD88106','CLUB','CREDIT','QA-HOT-BUYER','QA-CLUB',100,0,100,'TO_SHIP',
                        '2026-12-01 06:00:00',NULL)
                """);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,
                    spu_name_snapshot,sku_spec_snapshot,ordered_qty,shipped_qty,accepted_qty,unit_price,line_payable_amount)
                VALUES (88101,'DD88101','ZS88101','HOT-GOODS-A','HOT-A1','热销甲','标准装',1,0,0,10,10),
                       (88102,'DD88101','ZS88102','HOT-GOODS-A','HOT-A2','热销甲礼盒','礼盒装',1,0,0,40,40),
                       (88103,'DD88102','ZS88101','HOT-GOODS-A','HOT-A1','热销甲','标准装',1,0,0,10,10),
                       (88104,'DD88103','ZS88101','HOT-GOODS-A','HOT-A1','热销甲','标准装',1,0,0,10,10),
                       (88105,'DD88104','ZS88103','HOT-GOODS-B','HOT-B1','热销乙','标准装',1,0,0,30,30),
                       (88106,'DD88105','ZS88103','HOT-GOODS-B','HOT-B1','热销乙','标准装',1,0,0,30,30),
                       (88107,'DD88106','ZS88102','HOT-GOODS-A','HOT-A2','热销甲礼盒','礼盒装',1,0,0,40,40)
                """);
        jdbc.update("""
                INSERT INTO contract_template_version (id,template_code,version_no,title,content_html,status,activated_at)
                VALUES (88101,'HOT-TPL',1,'热销合同','<p>合同</p>','ACTIVE','2026-12-01 00:00:00')
                """);
        jdbc.update("""
                INSERT INTO contract_order_agreement (id,contract_no,order_no,club_code,template_code,
                    template_version_no,contract_amount,credit_days,status,signed_at,signed_pdf)
                VALUES (88101,'HT88104','DD88104','QA-CLUB','HOT-TPL',1,100,30,'SIGNED','2026-12-01 05:00:00',
                        JSON_OBJECT('file_key','hot/contract.pdf','url','')),
                       (88102,'HT88105','DD88105','QA-CLUB','HOT-TPL',1,100,30,'PENDING_SIGN',NULL,NULL),
                       (88103,'HT88106','DD88106','QA-CLUB','HOT-TPL',1,100,30,'SIGNED','2026-12-01 07:00:00',
                        JSON_OBJECT('file_key','hot/contract2.pdf','url',''))
                """);
        jdbc.update("""
                INSERT INTO finance_receivable (id,receivable_no,order_no,club_code,receivable_amount,
                    adjusted_amount,received_amount,due_date,status)
                VALUES (88101,'AR88101','DD88106','QA-CLUB',100,100,0,'2026-12-31','CLOSED')
                """);
    }

    private Map<String, Object> manual(String product, int rowNo, int position, String startAt, String endAt) {
        return new HashMap<>(Map.of("saleProductNo", product, "rowNo", rowNo, "position", position,
                "startAt", startAt, "endAt", endAt));
    }

    private void visibility(String id, long version, boolean enabled, int expected) throws Exception {
        admin.write("PUT", ADMIN + "/" + id + "/visibility", Map.of("version", version, "enabled", enabled), expected);
    }

    private JsonNode postManual(String bearer, Map<String, Object> body, String key, int expected) throws Exception {
        return send(bearer, "POST", ADMIN, body, key, expected);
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

    private JsonNode publicHome(int expected) throws Exception {
        return publicGet(HOME, expected);
    }

    private JsonNode publicGet(String path, int expected) throws Exception {
        var response = client.send(HttpRequest.newBuilder(uri("").resolve(path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(path + response.body()).isEqualTo(expected);
        return json.readTree(response.body());
    }

    private static void assertPrice(JsonNode node, String expected) {
        assertThat(node.decimalValue()).isEqualByComparingTo(new BigDecimal(expected));
    }
}
