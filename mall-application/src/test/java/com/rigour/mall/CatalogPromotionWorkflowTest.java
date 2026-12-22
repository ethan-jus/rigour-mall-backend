package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Testcontainers
@ActiveProfiles("local")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogPromotionWorkflowTest {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);

    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final String PROMOTIONS = "/api/admin/v1/promotions";
    private static final String RULES = PROMOTIONS + "/rules";
    private static final String DEFAULT = PROMOTIONS + "/default";
    private static final String SALEABLE = "/api/admin/v1/catalog/products/saleable-options";
    private static final Map<String, Object> CONDITION =
            Map.of("skuCode", "PROMO-SKU-CONDITION", "quantity", 2, "unitMode", "CASE");
    private static final Map<String, Object> GIFT =
            Map.of("skuCode", "PROMO-SKU-GIFT", "quantity", 3, "unitMode", "SINGLE");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("mall.dev.username", () -> "promotion-tester");
        properties.add("mall.dev.password", () -> PASSWORD);
    }

    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void promotionLifecyclePreservesVersionsHistoryAndDefaultConfiguration() throws Exception {
        seedCatalog();
        send(401, "GET", RULES, null, null, null);
        String token = send(200, "POST", "/api/admin/v1/auth/login",
                Map.of("username", "promotion-tester", "password", PASSWORD), null, null)
                .get("accessToken").asString();

        var empty = send(200, "GET", RULES, null, token, null);
        assertThat(empty.get("defaultPromotion").isNull()).isTrue();
        assertThat(empty.get("items").size()).isZero();

        var create = Map.of("name", "球拍组合赠品", "condition", CONDITION, "gift", GIFT, "minOrderAmount", 100);
        var badGift = new LinkedHashMap<>(GIFT);
        badGift.put("quantity", 0);
        var invalid = send(400, "POST", RULES, Map.of("condition", CONDITION, "gift", badGift, "minOrderAmount", 100),
                token, "invalid-gift-count");
        assertThat(invalid.get("code").asString()).isEqualTo("VALIDATION_FAILED");
        assertThat(invalid.get("detail").asString()).contains("赠品", "数量", "正整数");
        assertThat(invalid.at("/errors/0/field").asString()).isEqualTo("gift.quantity");
        assertThat(invalid.at("/errors/0/message").asString()).contains("正整数");
        var invalidKeyword = send(400, "GET", RULES + "?keyword=" + "a".repeat(101), null, token, null);
        assertThat(invalidKeyword.at("/errors/0/field").asString()).isEqualTo("keyword");
        assertThat(invalidKeyword.get("detail").asString()).contains("关键词", "100");
        for (String field : List.of("ruleNo", "id")) {
            var assigned = new LinkedHashMap<String, Object>(create);
            assigned.put(field, "MZ17");
            var issue = send(400, "POST", RULES, assigned, token, "reject-" + field);
            assertThat(issue.path("reasonCode").asString()).isEqualTo("73000137");
            assertThat(issue.path("reason").asString()).isEqualTo("PROMOTION_NUMBER_ASSIGNED");
            assertThat(issue.at("/errors/0/field").asString()).isEqualTo(field);
        }
        rejectScheduledGift("POST", RULES, create, token, "create-rule");
        var saved = send(201, "POST", RULES, create, token, "create-rule");
        assertThat(saved.get("version").asLong()).isEqualTo(1);
        assertThat(send(201, "POST", RULES, create, token, "create-rule")).isEqualTo(saved);
        String ruleNo = saved.get("ruleNo").asString();
        assertThat(ruleNo).matches("MZ[1-9][0-9]{0,18}").isEqualTo(jdbc.queryForObject(
                "SELECT CONCAT('MZ',id) FROM catalog_promo_gift_rule WHERE rule_no=?", String.class, ruleNo));
        String rulePath = RULES + "/" + ruleNo;
        String editor = verifyPickerPermissions(token, rulePath);
        String legacyNumber = "PRM-125866570681401344";
        jdbc.update("UPDATE catalog_promo_gift_rule SET legacy_rule_no = ? WHERE rule_no = ?", legacyNumber, ruleNo);
        String legacyRulePath = RULES + "/" + legacyNumber;
        assertThat(send(200, "GET", legacyRulePath, null, token, null).get("ruleNo").asString()).isEqualTo(ruleNo);
        var current = send(200, "GET", rulePath, null, token, null);
        assertThat(current.at("/condition/packQty").asInt()).isEqualTo(6);
        assertThat(current.at("/gift/packQty").asInt()).isOne();

        var edit = new LinkedHashMap<String, Object>(create);
        edit.put("name", "球拍赠品更新");
        edit.put("version", 1);
        assertThat(send(409, "POST", RULES, edit, token, "create-rule").get("code").asString())
                .isEqualTo("STATE_CONFLICT");
        rejectScheduledGift("PUT", rulePath, edit, token, "edit-rule");
        var updated = send(200, "PUT", rulePath, edit, token, "edit-rule");
        assertThat(updated.get("version").asLong()).isEqualTo(2);
        assertThat(send(200, "PUT", legacyRulePath, edit, token, "edit-rule")).isEqualTo(updated);
        assertThat(send(409, "PUT", rulePath, edit, token, "stale-rule").get("code").asString())
                .isEqualTo("VERSION_CONFLICT");

        // 单位与数量分别合法但相乘超出基础件上限，历史异常配置不得生效。
        jdbc.update("UPDATE catalog_promo_gift_rule_item SET quantity=2147483647 WHERE rule_no=? AND item_role='CONDITION' AND deleted=0", ruleNo);
        send(409, "PATCH", rulePath + "/status", Map.of("active", true, "version", 2), token, "reject-overflow");
        jdbc.update("UPDATE catalog_promo_gift_rule_item SET quantity=2 WHERE rule_no=? AND item_role='CONDITION' AND deleted=0", ruleNo);
        rejectScheduledGift("PATCH", rulePath + "/status", Map.of("active", true, "version", 2), token, "activate-rule");
        var active = send(200, "PATCH", rulePath + "/status", Map.of("active", true, "version", 2), token, "activate-rule");
        assertThat(active.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(active.get("activatedAt").isString()).isTrue();
        assertThat(send(200, "PATCH", rulePath + "/status", Map.of("active", true, "version", 2), token, "activate-rule"))
                .isEqualTo(active);
        var filtered = send(200, "GET", RULES + "?keyword=" + ruleNo + "&status=ACTIVE&page=1&size=1", null, token, null);
        assertThat(filtered.get("total").asLong()).isEqualTo(1);
        assertThat(filtered.get("activeCount").asLong()).isEqualTo(1);
        assertThat(filtered.get("items").get(0).get("ruleNo").asString()).isEqualTo(ruleNo);

        // 仅有管理买赠权限的员工可以维护已生效规则，不能删除有生效历史的规则。
        var live = send(200, "GET", rulePath, null, editor, null);
        assertThat(live.get("allowedActions").toString()).contains("EDIT", "DEACTIVATE").doesNotContain("DELETE");
        var paused = send(200, "PATCH", rulePath + "/status", Map.of("active", false, "version", 3), editor, "pause-rule");
        assertThat(paused.get("status").asString()).isEqualTo("DRAFT");
        assertThat(paused.get("activatedAt").asString()).isEqualTo(active.get("activatedAt").asString());
        assertThat(send(409, "DELETE", rulePath + "?version=4", null, token, "delete-history").get("code").asString())
                .isEqualTo("STATE_CONFLICT");

        String draftNo = send(201, "POST", RULES, create, token, "second-rule").get("ruleNo").asString();
        assertThat(draftNo).matches("MZ[1-9][0-9]{0,18}").isNotEqualTo(ruleNo);
        String draftPath = RULES + "/" + draftNo;
        send(204, "DELETE", draftPath + "?version=1", null, token, "delete-draft");
        send(204, "DELETE", draftPath + "?version=1", null, token, "delete-draft");
        send(404, "GET", draftPath, null, token, null);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM catalog_promo_gift_rule_item WHERE deleted = 1 AND rule_no = ?", Integer.class, draftNo))
                .isEqualTo(2);
        var linked = send(201, "POST", RULES, create, token, "after-draft-deletion").get("ruleNo").asString();
        assertThat(linked).matches("MZ[1-9][0-9]{0,18}").isNotIn(ruleNo, draftNo);
        // 迁移前的历史订单仍可能指向旧编号。缺少激活时间也必须保护关联。
        jdbc.update("UPDATE catalog_promo_gift_rule SET legacy_rule_no='PR-007' WHERE rule_no=?", linked);
        jdbc.update("""
                INSERT INTO trade_order(id, order_no, order_type, pay_mode, user_no, goods_amount, payable_amount, status)
                VALUES (963,'DD963','PERSONAL','CASH','PROMO-BUYER',150,150,'COMPLETED')
                """);
        jdbc.update("""
                INSERT INTO trade_order_gift(id, order_no, rule_no, sku_code, gift_name_snapshot, planned_qty)
                VALUES(964,'DD963','PR-007','PROMO-SKU-GIFT','历史赠品',3)
                """);
        assertThat(send(200, "GET", RULES + "/" + linked, null, token, null).get("allowedActions").toString())
                .doesNotContain("DELETE");
        assertThat(send(409, "DELETE", RULES + "/PR-007?version=1", null, token, "reject-referenced-rule")
                .get("detail").asString()).contains("订单引用");

        var absent = Map.of("enabled", false, "version", 0);
        send(204, "PUT", DEFAULT, absent, token, "close-before-config");
        send(204, "PUT", DEFAULT, absent, token, "close-before-config");
        var defaultInput = Map.of("enabled", true, "minOrderAmount", new BigDecimal("300.5000"),
                "gift", GIFT, "version", 0);
        for (String field : List.of("ruleNo", "id")) {
            var assigned = new LinkedHashMap<String, Object>(defaultInput);
            assigned.put(field, "MZ17");
            var issue = send(400, "PUT", DEFAULT, assigned, token, "reject-default-" + field);
            assertThat(issue.path("reasonCode").asString()).isEqualTo("73000138");
            assertThat(issue.path("reason").asString()).isEqualTo("PROMOTION_DEFAULT_NUMBER_ASSIGNED");
            assertThat(issue.at("/errors/0/field").asString()).isEqualTo(field);
        }
        rejectScheduledGift("PUT", DEFAULT, defaultInput, token, "set-default");
        String defaultNo = send(200, "PUT", DEFAULT, defaultInput, token, "set-default").get("ruleNo").asString();
        assertThat(defaultNo).isEqualTo("PR-DEFAULT-MINI_PROGRAM");
        String defaultPath = RULES + "/" + defaultNo;
        var defaultConfig = send(200, "GET", RULES, null, token, null).get("defaultPromotion");
        assertThat(defaultConfig.get("condition").isNull()).isTrue();
        assertThat(defaultConfig.get("ruleType").asString()).isEqualTo("DEFAULT_GIFT");
        assertThat(defaultConfig.get("status").asString()).isEqualTo("DRAFT");
        assertThat(defaultConfig.get("enabled").asBoolean()).isTrue();
        send(409, "PUT", DEFAULT, defaultInput, token, "duplicate-default");

        send(200, "PATCH", defaultPath + "/status", Map.of("active", true, "version", 1), token, "activate-default");
        var activeDefault = send(200, "GET", defaultPath, null, editor, null);
        assertThat(activeDefault.get("allowedActions").toString()).contains("DISABLE_DEFAULT", "EDIT");
        var closed = send(200, "PUT", DEFAULT, Map.of("enabled", false, "version", 2), editor, "close-default");
        assertThat(closed.get("ruleNo").asString()).isEqualTo(defaultNo);
        var closedConfig = send(200, "GET", defaultPath, null, token, null);
        assertThat(closedConfig.get("status").asString()).isEqualTo("DISABLED");
        assertThat(closedConfig.get("enabled").asBoolean()).isFalse();
        assertThat(closedConfig.get("minOrderAmount").decimalValue()).isEqualByComparingTo("300.5000");
        assertThat(closedConfig.at("/gift/skuCode").asString()).isEqualTo("PROMO-SKU-GIFT");
        send(409, "PATCH", defaultPath + "/status", Map.of("active", true, "version", 3), token, "while-closed");
        send(200, "PUT", DEFAULT, Map.of("enabled", true, "version", 3), token, "reopen-default");
        assertThat(send(200, "GET", defaultPath, null, token, null).get("status").asString()).isEqualTo("DRAFT");

        // 打开选品弹窗后，规格或品类状态可能变化。保存与生效都必须复核。
        jdbc.update("UPDATE catalog_sku SET pieces_per_box=0 WHERE sku_code='PROMO-SKU-GIFT'");
        send(409, "POST", RULES, create, token, "bad-gift-pack");
        send(409, "PATCH", defaultPath + "/status", Map.of("active", true, "version", 4), token, "bad-default-pack");
        jdbc.update("UPDATE catalog_sku SET pieces_per_box=8 WHERE sku_code='PROMO-SKU-GIFT'");
        jdbc.update("UPDATE catalog_sku SET deleted = 1 WHERE sku_code = 'PROMO-SKU-GIFT'");
        var deletedGift = send(409, "POST", RULES, create, token, "deleted-gift");
        assertThat(deletedGift.get("reason").asString()).isEqualTo("PROMOTION_GIFT_UNAVAILABLE");
        assertThat(deletedGift.get("reasonCode").isString()).isTrue();
        assertThat(deletedGift.get("reasonCode").asString()).isEqualTo("73000093");
        assertThat(deletedGift.get("detail").asString())
                .contains("赠送商品规格", "重新选择赠品");
        send(409, "PATCH", defaultPath + "/status", Map.of("active", true, "version", 4), token, "deleted-default");
        jdbc.update("UPDATE catalog_sku SET deleted = 0 WHERE sku_code = 'PROMO-SKU-GIFT'");
        jdbc.update("UPDATE catalog_category SET status = 'DISABLED' WHERE code = 'PROMO-CAT'");
        assertThat(send(409, "POST", RULES, create, token, "inactive-category").get("detail").asString())
                .contains("条件商品规格", "重新选择条件商品");
        jdbc.update("UPDATE catalog_category SET status = 'ENABLED' WHERE code = 'PROMO-CAT'");
        jdbc.update("UPDATE catalog_sku SET status = 'DISABLED' WHERE sku_code = 'PROMO-SKU-GIFT'");
        assertThat(send(409, "PATCH", defaultPath + "/status", Map.of("active", true, "version", 4), token, "invalid-gift")
                .get("code").asString()).isEqualTo("STATE_CONFLICT");
    }

    // 与随后的合法操作共用幂等键，错误请求不得改变生效状态、版本或占用请求键。
    private void rejectScheduledGift(String method, String path, Map<String, ?> input, String token, String key)
            throws Exception {
        for (String field : List.of("validTo", "validFrom", "startTime", "endTime", "startAt", "endAt")) {
            var scheduled = new LinkedHashMap<String, Object>(input);
            scheduled.put("clientRemark", "旧版扩展字段");
            scheduled.put(field, "2030-01-01T00:00:00+08:00");
            var issue = send(400, method, path, scheduled, token, key);
            assertThat(issue.path("reasonCode").asString()).isEqualTo("73000139");
            assertThat(issue.path("reason").asString()).isEqualTo("PROMOTION_MANUAL_ONLY");
            assertThat(issue.at("/errors/0/field").asString()).isEqualTo(field);
            assertThat(issue.get("detail").asString()).contains("手动", "起止时间");
        }
    }

    private String verifyPickerPermissions(String admin, String rulePath) throws Exception {
        String creator = pickerUser(admin, "PICK_CREATE", "onSale.create");
        String editor = pickerUser(admin, "PICK_EDIT", "onSale.promotions", "onSale.edit");
        var options = send(200, "GET", SALEABLE, null, creator, null);
        assertThat(options).hasSize(2);
        assertThat(send(200, "GET", SALEABLE, null, editor, null)).isEqualTo(options);
        String promoter = pickerUser(admin, "PICK_PROMO_ONLY", "onSale.promotions");
        send(403, "GET", SALEABLE, null, promoter, null);
        String promotionPicker = SALEABLE + "?scene=PROMOTION";
        send(200, "GET", promotionPicker, null, promoter, null);
        send(403, "GET", promotionPicker, null, creator, null);
        assertThat(send(200, "GET", promotionPicker, null, editor, null)).hasSize(2);
        send(400, "GET", SALEABLE + "?scene=UNKNOWN", null, editor, null);
        String oldPicker = "/api/admin/v1/catalog/products/options?scene=";
        send(403, "GET", oldPicker + "LISTING", null, promoter, null);
        send(200, "GET", oldPicker + "PROMOTION", null, promoter, null);
        send(403, "GET", oldPicker + "PROMOTION", null, creator, null);
        send(403, "GET", oldPicker + "LISTING", null, editor, null);
        send(200, "GET", oldPicker + "PROMOTION", null, editor, null);
        send(200, "GET", oldPicker + "LISTING", null, creator, null);
        // 无买赠入口权限时，有新增货架权限也不能查看或创建促销。
        send(403, "GET", RULES, null, creator, null);
        send(403, "GET", rulePath, null, creator, null);
        send(403, "POST", RULES, Map.of("condition", CONDITION, "gift", GIFT, "minOrderAmount", 100),
                creator, "deny-promotion-entry");
        send(200, "GET", RULES, null, promoter, null);
        send(200, "GET", rulePath, null, promoter, null);
        // 编辑草稿可读取在售选品，不随之获得买赠选品权限。
        String draftEditor = pickerUser(admin, "PICK_LISTING", "onSale.edit");
        send(200, "GET", SALEABLE, null, draftEditor, null);
        send(403, "GET", promotionPicker, null, draftEditor, null);
        // 促销按钮不授予新增货架权限，单独编辑货架也不授予管理促销权限。
        send(403, "POST", "/api/admin/v1/catalog/listings", Map.of(
                "productCode", "PROMO-MASTER-GIFT", "skuCode", "PROMO-SKU-GIFT", "saleUnitMode", "SINGLE",
                "boxQty", 1, "description", "赠品", "imageFileKeys", List.of("catalog/gift.png")), promoter, "deny-listing");
        send(403, "POST", RULES, Map.of("condition", CONDITION, "gift", GIFT, "minOrderAmount", 100),
                draftEditor, "deny-promotion");
        return promoter;
    }

    private String pickerUser(String admin, String code, String... actions) throws Exception {
        var grants = Stream.concat(Stream.of("onSale"), Stream.of(actions))
                .map(permission -> Map.of("code", permission, "scope", "ALL")).toList();
        send(201, "POST", "/api/admin/v1/system/roles",
                Map.of("code", code, "name", code, "enabled", true, "grants", grants), admin, null);
        String password = "T8" + UUID.randomUUID().toString().substring(0, 12);
        send(201, "POST", "/api/admin/v1/system/accounts", Map.of("username", code, "name", code,
                "password", password, "roles", List.of(code), "units", List.of(1)), admin, null);
        return send(200, "POST", "/api/admin/v1/auth/login", Map.of("username", code, "password", password),
                null, null).get("accessToken").asString();
    }

    private void seedCatalog() {
        jdbc.update("""
                INSERT INTO catalog_category (id, code, name, status, published)
                VALUES (931, 'PROMO-CAT', '买赠品类', 'ENABLED', 1)
                """);
        jdbc.update("""
                INSERT INTO catalog_spu (id, code, name, category_code, master_status) VALUES
                    (941, 'PROMO-MASTER-CONDITION', '条件商品', 'PROMO-CAT', 'ACTIVE'),
                    (942, 'PROMO-MASTER-GIFT', '赠品', 'PROMO-CAT', 'ACTIVE')
                """);
        jdbc.update("""
                INSERT INTO catalog_sku (id, product_code, sku_code, spec_summary, base_price, pieces_per_box, sale_uom, min_sale_qty)
                VALUES (951, 'PROMO-MASTER-CONDITION', 'PROMO-SKU-CONDITION', '条件商品规格', 12.50, 6, 'BOX', 1),
                       (952, 'PROMO-MASTER-GIFT', 'PROMO-SKU-GIFT', '赠品规格', 4.25, 8, 'PIECE', 1)
                """);
    }

    private JsonNode send(int status, String method, String path, Object body, String token, String key) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return response.body().isEmpty() ? null : json.readTree(response.body());
    }
}
