package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.JsonNode;

/** 真实管理端促销和小程序下单。主档按每箱 12 件起订，在售及买赠按每箱 6 件折算。 */
class CatalogGiftCheckoutWorkflowTest extends AdminHttpTestSupport {
    private static final String CATALOG = "/api/admin/v1/catalog";
    private static final String RULES = "/api/admin/v1/promotions/rules";
    private static final String ORDERS = "/api/mini/v1/trade/orders";
    private static final String PICKER = CATALOG + "/products/options?scene=PROMOTION";
    private static final String FULL_PICKER = CATALOG + "/products/saleable-options?scene=PROMOTION";
    private final HttpClient client = HttpClient.newHttpClient();
    @Autowired StringRedisTemplate tokens;

    @Test
    void onlyPublishedGiftsUseCurrentListingPacksAndKeepTheOriginalDealAfterMasterChanges() throws Exception {
        seed();
        String buyer = token(39801);
        String admin = call(null, "POST", "/api/admin/v1/auth/login",
                Map.of("username", "developer", "password", BOOTSTRAP), null, 200).get("accessToken").asString();
        var rule = Map.of("name", "买二箱送一箱", "minOrderAmount", 0,
                "condition", Map.of("skuCode", "CHECK-A", "quantity", 2, "unitMode", "CASE"),
                "gift", Map.of("skuCode", "GIFT-B", "quantity", 1, "unitMode", "CASE"));
        var activate = Map.of("active", true, "version", 1);

        var picker = call(admin, "GET", PICKER, null, null, 200);
        assertThat(find(picker, "CHECK-A").get("defaultPackQty").asInt()).isEqualTo(6);
        assertThat(find(picker, "GIFT-B").get("defaultPackQty").asInt()).isEqualTo(6);
        verifyGiftPack(admin, 6);
        var defaultInput = Map.of("enabled", true, "version", 0, "minOrderAmount", 1,
                "gift", Map.of("skuCode", "GIFT-B", "quantity", 1, "unitMode", "SINGLE"));
        String defaultNo = call(admin, "PUT", "/api/admin/v1/promotions/default", defaultInput, "save-default", 200)
                .get("ruleNo").asString();
        var saved = call(admin, "POST", RULES, rule, "save", 201);
        String number = saved.get("ruleNo").asString();
        String path = RULES + "/" + number + "/status";
        assertThat(jdbc.queryForList("SELECT pack_qty FROM catalog_promo_gift_rule_item WHERE rule_no=?",
                Integer.class, number)).containsExactly(6, 6);

        for (String category : List.of("PARENT-GIFT", "SUB-GIFT")) {
            jdbc.update("UPDATE catalog_category SET published=0 WHERE code=?", category);
            var unavailable = call(admin, "GET", RULES + "/" + number, null, null, 200);
            assertThat(unavailable.at("/gift/available").asBoolean()).isFalse();
            assertThat(unavailable.at("/condition/available").asBoolean()).isTrue();
            assertThat(unavailable.at("/condition/conditionListed").asBoolean()).isTrue();
            var stats = call(admin, "GET", CATALOG + "/listings", null, null, 200).get("stats");
            assertThat(stats.get("onSaleCount").asLong()).isEqualTo(2);
            assertThat(stats.get("visibleCount").asLong()).isEqualTo(1);
            var reduced = call(admin, "GET", PICKER, null, null, 200);
            assertThat(reduced.get("items").valueStream().map(row -> row.get("skuCode").asString()))
                    .doesNotContain("GIFT-B");
            assertThat(call(admin, "GET", FULL_PICKER, null, null, 200).valueStream()
                    .map(row -> row.get("productCode").asString())).doesNotContain("GIFT-P");
            call(admin, "POST", RULES, rule, "reject-new-" + category, 409);
            call(admin, "PATCH", path, activate, "reject-active-" + category, 409);
            jdbc.update("UPDATE catalog_category SET published=1 WHERE code=?", category);
        }
        call(admin, "PATCH", path, activate, "activate", 200);
        var purchase = Map.of("addressId", "39811", "settlementMode", "CASH",
                "items", List.of(Map.of("offerId", "ZS39815", "skuCode", "CHECK-A", "quantity", 2)));
        assertThat(call(admin, "GET", RULES + "/" + number, null, null, 200)
                .at("/gift/available").asBoolean()).isTrue();
        // 购物车仅有赠品规格，未买条件商品时保留已公开条件及完整差额。
        var cart = call(buyer, "POST", "/api/mini/v1/trade/cart/items",
                Map.of("offerId", "ZS39816", "skuCode", "GIFT-B", "quantity", 2), "add-gift", 200);
        assertThat(cart.at("/promotionOptions/0/conditionSkuCode").asString()).isEqualTo("CHECK-A");
        assertThat(cart.at("/promotionOptions/0/purchasedQty").asInt()).isZero();
        assertThat(cart.at("/promotionOptions/0/requiredQty").asInt()).isEqualTo(2);
        assertThat(cart.at("/promotionOptions/0/remainingQty").asInt()).isEqualTo(2);
        // 先保存的默认满赠主键更小。商品买赠优先，手选仍遵循明确选择。
        call(admin, "PATCH", RULES + "/" + defaultNo + "/status", activate, "activate-default", 200);
        jdbc.update("UPDATE catalog_category SET published=0 WHERE code='PARENT-GIFT'");
        var paused = call(admin, "GET", RULES + "/" + number, null, null, 200);
        assertThat(paused.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(paused.at("/gift/available").asBoolean()).isFalse();
        assertThat(call(buyer, "POST", ORDERS + "/quote", purchase, null, 200).get("promotionOptions")).isEmpty();
        jdbc.update("UPDATE catalog_category SET published=1 WHERE code='PARENT-GIFT'");
        var priority = call(buyer, "POST", ORDERS + "/quote", purchase, null, 200);
        assertThat(priority.at("/promotionOptions/0/selectionId").asString()).isEqualTo(number);
        assertThat(priority.at("/promotionOptions/0/selected").asBoolean()).isTrue();
        assertThat(priority.at("/promotionOptions/1/selected").asBoolean()).isFalse();
        var request = new LinkedHashMap<String, Object>(purchase);
        request.put("promotionSelectionIds", List.of(defaultNo));
        var manual = call(buyer, "POST", ORDERS + "/quote", request, null, 200);
        assertThat(manual.at("/promotionOptions/1/selected").asBoolean()).isTrue();
        request.put("promotionSelectionIds", List.of(number));
        var quoted = call(buyer, "POST", ORDERS + "/quote", request, null, 200);
        assertThat(quoted.at("/promotionOptions/0/gift/packQty").asInt()).isEqualTo(6);
        var submission = new LinkedHashMap<String, Object>(purchase);
        submission.put("quoteToken", quoted.get("quoteToken").asString());
        // 旧档案允许缺单位，新增交易必须在预结算和提交时都能冻结实购及赠品的基础单位。
        for (String product : List.of("CHECK-GOODS", "GIFT-P")) {
            String unit = jdbc.queryForObject("SELECT unit_name FROM catalog_spu WHERE code=?", String.class, product);
            jdbc.update("UPDATE catalog_spu SET unit_name='   ' WHERE code=?", product);
            call(buyer, "POST", ORDERS + "/quote", request, null, 409);
            call(buyer, "POST", ORDERS, submission, "unit-missing-" + product, 409);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order", Long.class)).isZero();
            jdbc.update("UPDATE catalog_spu SET unit_name=? WHERE code=?", unit, product);
        }
        jdbc.update("UPDATE catalog_listing SET box_qty=8, case_pack_qty=8 WHERE sku_code='GIFT-B'");
        call(buyer, "POST", ORDERS, submission, "gift-pack-changed", 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order", Long.class)).isZero();
        jdbc.update("UPDATE catalog_listing SET box_qty=6, case_pack_qty=6 WHERE sku_code='GIFT-B'");
        submission.put("quoteToken", call(buyer, "POST", ORDERS + "/quote", request, null, 200).get("quoteToken").asString());
        String no = call(buyer, "POST", ORDERS, submission, "checkout", 201).get("orderNo").asString();
        assertThat(jdbc.queryForObject("SELECT ordered_qty FROM trade_order_item WHERE order_no=?", Integer.class, no))
                .isEqualTo(12);
        assertThat(jdbc.queryForObject("SELECT planned_qty FROM trade_order_gift WHERE order_no=?", Integer.class, no))
                .isEqualTo(6);

        assertFrozenGift(no, number, 6);
        // 生效后尝试停售，按主档箱规回退会使赠品超限，必须回滚货架操作。
        jdbc.update("UPDATE catalog_promo_gift_rule_item SET quantity=200000000 WHERE rule_no=? AND item_role='GIFT'", number);
        var blocked = call(admin, "PATCH", CATALOG + "/listings/ZS39816/status",
                Map.of("status", "OFF_SHELF", "version", 1), "overflow-rollback", 409);
        assertThat(blocked.get("detail").asString()).contains("买赠数量", number);
        verifyGiftPack(admin, 6);
        jdbc.update("UPDATE catalog_promo_gift_rule_item SET quantity=1 WHERE rule_no=? AND item_role='GIFT'", number);
        // 同一条生效促销，停售前的报价须重算，旧订单仍保留每箱 6 件的成交记录。
        var oldQuote = call(buyer, "POST", ORDERS + "/quote", request, null, 200);
        submission.put("quoteToken", oldQuote.get("quoteToken").asString());
        call(admin, "PATCH", CATALOG + "/listings/ZS39816/status",
                Map.of("status", "OFF_SHELF", "version", 1), "withdraw-gift", 200);
        // 纯赠品可按主档箱规继续赠送，但停售的货架不再对外展示或接受加购。
        var hiddenGift = call(null, "GET", "/api/mini/v1/catalog/products/ZS39816", null, null, 404);
        assertThat(hiddenGift.get("detail").asString()).contains("已下架", "重新选择");
        call(buyer, "POST", "/api/mini/v1/trade/cart/items",
                Map.of("offerId", "ZS39816", "skuCode", "GIFT-B", "quantity", 2), "stopped-gift", 409);
        verifyGiftPack(admin, 12);
        assertThat(call(admin, "GET", RULES + "/" + number, null, null, 200)
                .at("/gift/packQty").asInt()).isEqualTo(12);
        call(buyer, "POST", ORDERS, submission, "stale-gift-quote", 409);
        var currentQuote = call(buyer, "POST", ORDERS + "/quote", request, null, 200);
        assertThat(currentQuote.at("/promotionOptions/0/gift/packQty").asInt()).isEqualTo(12);
        submission.put("quoteToken", currentQuote.get("quoteToken").asString());
        String second = call(buyer, "POST", ORDERS, submission, "new-pack", 201).get("orderNo").asString();
        assertThat(jdbc.queryForObject("SELECT planned_qty FROM trade_order_gift WHERE order_no=?", Integer.class, second))
                .isEqualTo(12);

        jdbc.update("UPDATE catalog_category SET name='改后品类' WHERE code='SUB-GIFT'");
        jdbc.update("UPDATE catalog_spu SET unit_name='盒', name='改后商品' WHERE code='GIFT-P'");
        jdbc.update("UPDATE catalog_sku SET spec_summary='改后规格',pieces_per_box=18");
        assertFrozenGift(no, number, 6);
        assertFrozenGift(second, number, 12);
        jdbc.update("UPDATE supply_supplier SET name='改后供应商' WHERE supplier_code='SUP-01'");
        var member = call(buyer, "GET", ORDERS + "/" + no, null, null, 200);
        var gift = find(member, "GIFT-B");
        assertThat(gift.get("skuSpec").asString()).isEqualTo("蓝色");
        assertThat(gift.get("productName").asString()).isEqualTo("赠送清洁布");
        assertThat(gift.get("categoryName").asString()).isEqualTo("清洁耗材");
        assertThat(gift.get("baseUnit").asString()).isEqualTo("件");
        assertThat(gift.get("saleUnit").asString()).isEqualTo("CASE");
        assertThat(gift.get("saleQuantity").asInt()).isOne();
        assertThat(gift.get("packQty").asInt()).isEqualTo(6);
        assertThat(gift.get("quantity").asInt()).isEqualTo(6);
        assertThat(gift.has("supplierName")).isFalse();

        // 纯赠品不要求货架。条件停售时配置仍生效，单独提示条件暂时不可达，不阻止停用和编辑。
        call(admin, "PATCH", CATALOG + "/listings/ZS39815/status",
                Map.of("status", "OFF_SHELF", "version", 1), "withdraw-condition", 200);
        var hiddenProduct = call(null, "GET", "/api/mini/v1/catalog/products/ZS39815?quantity=2", null, null, 404);
        assertThat(hiddenProduct.get("detail").asString()).contains("已下架", "重新选择");
        call(buyer, "POST", ORDERS + "/quote", purchase, null, 409);
        var withdrawn = call(admin, "GET", RULES + "/" + number, null, null, 200);
        assertThat(withdrawn.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(withdrawn.at("/condition/available").asBoolean()).isTrue();
        assertThat(withdrawn.at("/condition/conditionListed").isBoolean()).isTrue();
        assertThat(withdrawn.at("/condition/conditionListed").asBoolean()).isFalse();
        assertThat(withdrawn.at("/gift/available").asBoolean()).isTrue();
        assertThat(withdrawn.at("/gift/conditionListed").isBoolean()).isFalse();
        var stopped = call(admin, "PATCH", path, Map.of("active", false, "version", 2), "pause", 200);
        assertThat(stopped.get("status").asString()).isEqualTo("DRAFT");
        var edited = new LinkedHashMap<String, Object>(rule);
        edited.put("name", "停售期间可编辑");
        edited.put("version", 3);
        assertThat(call(admin, "PUT", RULES + "/" + number, edited, "edit-stopped", 200)
                .at("/condition/conditionListed").asBoolean()).isFalse();
        var detail = call(admin, "GET", "/api/admin/v1/trade/orders/" + no, null, null, 200);
        assertThat(find(detail, "CHECK-A").get("skuSpec").asString()).isEqualTo("标准装");
        assertThat(find(detail, "GIFT-B").get("skuSpec").asString()).isEqualTo("蓝色");
        for (String sku : List.of("CHECK-A", "GIFT-B")) {
            var line = find(detail, sku);
            assertThat(line.at("/supplierNames/0").asString()).isEqualTo("成交供应商");
            assertThat(line.at("/sale/packQty").asInt()).isEqualTo(6);
            assertThat(line.at("/sale/quantity").asInt()).isEqualTo(sku.equals("CHECK-A") ? 2 : 1);
        }
    }

    private void assertFrozenGift(String orderNo, String ruleNo, int giftPack) {
        var snapshot = json.readTree(jdbc.queryForObject(
                "SELECT promotion_snapshot FROM trade_order_gift WHERE order_no=?", String.class, orderNo));
        assertThat(snapshot.get("ruleNo").asString()).isEqualTo(ruleNo);
        assertThat(snapshot.get("version").asLong()).isEqualTo(2);
        assertThat(snapshot.at("/condition/packQty").asInt()).isEqualTo(6);
        assertThat(snapshot.at("/condition/quantity").asInt()).isEqualTo(2);
        assertThat(snapshot.at("/gift/packQty").asInt()).isEqualTo(giftPack);
        assertThat(snapshot.at("/gift/skuSpec").asString()).isEqualTo("蓝色");
    }

    private void verifyGiftPack(String admin, int expected) throws Exception {
        var products = call(admin, "GET", FULL_PICKER, null, null, 200);
        assertThat(products.isArray()).isTrue();
        var gift = products.valueStream().filter(row -> "GIFT-P".equals(row.get("productCode").asString()))
                .findFirst().orElseThrow();
        assertThat(gift.at("/skus/0/defaultPackQty").asInt()).isEqualTo(expected);
        assertThat(gift.at("/skus/0/alreadyListed").asBoolean()).isTrue();
        assertThat(gift.path("supplierName").isNull() || !gift.has("supplierName")).isTrue();
        var legacy = call(admin, "GET", PICKER, null, null, 200);
        assertThat(find(legacy, "GIFT-B").get("defaultPackQty").asInt()).isEqualTo(expected);
    }

    private static JsonNode find(JsonNode page, String sku) {
        return page.get("items").valueStream().filter(row -> sku.equals(row.get("skuCode").asString()))
                .findFirst().orElseThrow();
    }

    private String token(long id) {
        byte[] opaque = new byte[32];
        new SecureRandom().nextBytes(opaque);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(opaque);
        tokens.opsForValue().set("rigour:mall:auth:mini:token:" + token, id + "|1", Duration.ofMinutes(20));
        return token;
    }
    private JsonNode call(String token, String method, String path, Object data, String key, int expected) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(15));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        request.header("Content-Type", "application/json").method(method, data == null
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(data)));
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("%s %s %s", method, path,
                response.statusCode() == expected ? "" : response.body()).isEqualTo(expected);
        return response.body().isEmpty() ? null : json.readTree(response.body());
    }

    private void seed() {
        jdbc.update("""
                INSERT INTO identity_user (id,user_no,display_name,verified_phone,phone_verified_at)
                VALUES (39801,'CHECK-MEMBER','买赠会员','13800000081',UTC_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO customer_user_address(id,user_id,receiver_name,receiver_phone,province_code,city_code,district_code,detail_address)
                VALUES (39811,39801,'收货人','13800000081','410000','410300','410311','买赠测试地址')
                """);
        jdbc.update("INSERT INTO trade_policy_version(id,policy_version,pay_timeout_minutes,effective_at) VALUES (39814,'GIFT',30,'2025-01-01')");
        jdbc.update("INSERT INTO supply_supplier(id,supplier_code,name) VALUES (39790,'SUP-01','成交供应商')");
        jdbc.update("""
                INSERT INTO catalog_category(id,code,name,parent_code,level,status,published)
                VALUES (39791,'PARENT-GIFT','赠品',NULL,1,'ENABLED',1),
                       (39792,'SUB-GIFT','清洁耗材','PARENT-GIFT',2,'ENABLED',1)
                """);
        jdbc.update("""
                INSERT INTO catalog_spu(id,code,name,category_code,master_status,unit_name)
                VALUES (39793,'GIFT-P','赠送清洁布','SUB-GIFT','ACTIVE','件')
                """);
        jdbc.update("UPDATE catalog_spu SET supplier_code='SUP-01'");
        jdbc.update("""
                INSERT INTO catalog_sku(id,product_code,sku_code,spec_summary,base_price,pieces_per_box,sale_uom,min_sale_qty)
                VALUES (39794,'GIFT-P','GIFT-B','蓝色',4.5,12,'BOX',1)
                """);
        jdbc.update("UPDATE catalog_sku SET sale_uom='BOX',min_sale_qty=1 WHERE sku_code='CHECK-A'");
        jdbc.update("""
                INSERT INTO catalog_listing(id,sale_product_no,channel_code,product_code,sku_code,display_title,sale_price,
                    status,sale_unit_mode,box_qty,case_pack_qty,description,first_published_at,published_at)
                VALUES (39815,'ZS39815','MINI_PROGRAM','CHECK-GOODS','CHECK-A','标准装',10,'ON_SALE','CASE',6,6,'整箱',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (39816,'ZS39816','MINI_PROGRAM','GIFT-P','GIFT-B','蓝色',4.5,'ON_SALE','CASE',6,6,'整箱',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """);
    }
}
