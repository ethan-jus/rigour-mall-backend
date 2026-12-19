package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.usecase.trade.checkout.MiniCart;
import com.rigour.mall.usecase.trade.checkout.PurchaseLine;
import java.math.BigDecimal;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** 实际 HTTP、MySQL、Redis 验证采购单和下单共用相同的主体、数量及乐观锁。 */
class MiniCartWorkflowTest extends AdminHttpTestSupport {
    private static final String CART = "/api/mini/v1/trade/cart";
    private static final String ITEMS = CART + "/items";
    private static final String ORDERS = "/api/mini/v1/trade/orders";
    private static final String CASE = "ZS39815";
    private static final String PIECE = "ZS39816";
    private final HttpClient client = HttpClient.newHttpClient();
    @Autowired StringRedisTemplate tokens;
    @Autowired MiniCart cart;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void verifiedBuyerOnlyAndAtomicCartMutationWithCheckoutDeduction() throws Exception {
        seed();
        String member = token(39801);
        String other = token(39802);
        call(null, "GET", CART, null, null, 401);
        call(token(39803), "GET", CART, null, null, 403);
        var invalidClub = call(member, "GET", CART + "?clubId=0", null, null, 400);
        assertThat(invalidClub.at("/errors/0/field").asString()).isEqualTo("clubId");
        assertThat(invalidClub.get("detail").asString()).contains("重新选择俱乐部");
        call(member, "GET", CART + "?clubId=39860", null, null, 404);
        call(member, "POST", ITEMS, boxes(2), null, 400);
        for (Number quantity : List.of(0, -1, 1.5, 1000001)) {
            var invalid = call(member, "POST", ITEMS, boxes(quantity), "invalid", 400);
            assertThat(invalid.at("/errors/0/field").asString()).isEqualTo("quantity");
            assertThat(invalid.get("detail").asString()).contains("数量");
            if (quantity.intValue() == 0) {
                assertThat(invalid.get("code").asString()).isEqualTo("VALIDATION_FAILED");
                assertThat(invalid.at("/errors/0/message").asString()).isEqualTo("购买数量至少为 1");
            }
        }
        var minimum = call(member, "POST", ITEMS, boxes(1), "minimum", 409);
        assertThat(minimum.get("detail").asString()).contains("起订量", "增加购买数量");
        call(member, "POST", ITEMS, Map.of("offerId", CASE, "skuCode", "CHECK-B", "quantity", 2), "sku", 409);
        assertThat(get(member).get("items").size()).isZero();

        var rollback = new TransactionTemplate(transactionManager);
        rollback.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        rollback.executeWithoutResult(status -> {
            cart.add(39801, null, new PurchaseLine(CASE, "CHECK-A", 2), "add");
            status.setRollbackOnly();
        });
        assertThat(get(member).get("items").size()).isZero();
        var added = call(member, "POST", ITEMS, boxes(2), "add", 200);
        var line = added.at("/items/0");
        assertThat(line.get("itemId").isString()).isTrue();
        assertThat(line.get("version").asString()).isEqualTo("1");
        assertThat(line.get("baseUnitQuantity").asInt()).isEqualTo(24);
        assertThat(line.get("minOrderQuantity").asLong()).isEqualTo(2);
        assertThat(line.get("selected").asBoolean()).isTrue();
        assertThat(line.get("available").asBoolean()).isTrue();
        money(line, "unitPrice", "120");
        money(added, "goodsAmount", "240");
        // 无论是否提供收货地区，销售授权都不能提前写入购物车或下单价。
        money(added, "payableAmount", "240");
        jdbc.update("UPDATE credit_risk_policy SET cash_discount_enabled=1,cash_discount=7.25 WHERE policy_version='ORDER-WARNING'");
        money(get(member), "payableAmount", "174");
        jdbc.update("UPDATE credit_risk_policy SET cash_discount_enabled=0 WHERE policy_version='ORDER-WARNING'");
        money(get(member), "payableAmount", "240");
        assertThat(added.at("/promotionOptions/0/eligible").asBoolean()).isFalse();
        money(added.at("/promotionOptions/0"), "remainingAmount", "10");
        call(member, "POST", ITEMS, boxes(2), "add", 409);
        assertThat(get(other).get("items").size()).isZero();
        String id = line.get("itemId").asString();
        // 加购后规格失效，禁止继续加购、增量及勾选，不能进入估价和赠品计算。
        jdbc.update("UPDATE catalog_sku SET pieces_per_box=0 WHERE sku_code='CHECK-A'");
        var unavailable = get(member);
        assertThat(unavailable.at("/items/0/available").asBoolean()).isFalse();
        assertThat(unavailable.get("promotionOptions")).isEmpty();
        money(unavailable, "goodsAmount", "0");
        call(member, "POST", ITEMS, boxes(2), "invalid-pack", 409);
        patch(member, List.of(Map.of("itemId", id, "version", "1", "quantity", 4)), 409);
        jdbc.update("UPDATE catalog_sku SET pieces_per_box=12 WHERE sku_code='CHECK-A'");
        var deselect = Map.of("itemId", id, "version", "1", "selected", false);
        patch(other, List.of(deselect), 404);
        call(other, "DELETE", ITEMS + "/" + id + "?version=1", null, null, 404);
        patch(member, List.of(deselect, deselect), 400);
        var noEdit = patch(member, List.of(Map.of("itemId", id, "version", "1")), 400);
        assertThat(noEdit.at("/errors/0/field").asString()).isEqualTo("items[0]");
        var noVersion = patch(member, List.of(Map.of("itemId", id, "version", "0", "selected", false)), 400);
        assertThat(noVersion.at("/errors/0/field").asString()).isEqualTo("items[0].version");
        patch(member, List.of(Map.of("itemId", id, "version", "1", "quantity", 2.1)), 400);
        patch(member, List.of(Map.of("itemId", id, "version", "1", "quantity", 1)), 409);
        money(patch(member, List.of(deselect), 200), "payableAmount", "0");
        var merged = call(member, "POST", ITEMS, boxes(1), "merge", 200);
        assertThat(merged.get("items").size()).isOne();
        assertThat(merged.at("/items/0/selected").asBoolean()).isTrue();
        assertThat(merged.at("/items/0/version").asString()).isEqualTo("3");
        assertThat(merged.at("/promotionOptions/0/eligible").asBoolean()).isTrue();
        money(merged, "goodsAmount", "360");
        call(member, "POST", ITEMS, boxes(1000000), "overflow", 400);

        var piece = Map.of("offerId", PIECE, "skuCode", "CHECK-B", "quantity", 1);
        var withPiece = call(member, "POST", ITEMS, piece, "piece", 200);
        String pieceId = withPiece.at("/items/0/itemId").asString();
        var changePiece = Map.of("itemId", pieceId, "version", "1", "selected", false);
        patch(member, List.of(changePiece, deselect), 409);
        assertThat(get(member).at("/items/0/selected").asBoolean()).isTrue();
        var changed = patch(member, List.of(changePiece, Map.of("itemId", id, "version", "3", "quantity", 4)), 200);
        assertThat(changed.get("selectedQuantity").asLong()).isEqualTo(4);
        assertThat(changed.get("totalQuantity").asLong()).isEqualTo(5);
        jdbc.update("UPDATE catalog_sku SET base_price=11,version=version+1 WHERE sku_code='CHECK-A'");
        money(get(member), "goodsAmount", "528");
        checkout(member, id);

        jdbc.update("UPDATE catalog_category SET published=0 WHERE code='CHECK'");
        var hidden = get(member);
        assertThat(hidden.at("/items/1/available").asBoolean()).isFalse();
        money(hidden, "goodsAmount", "0");
        patch(member, List.of(Map.of("itemId", pieceId, "version", "2", "selected", true)), 409);
        call(member, "DELETE", ITEMS + "/" + pieceId + "?version=2", null, null, 204);
        jdbc.update("UPDATE catalog_category SET published=1 WHERE code='CHECK'");
        clubs(member, other);
    }

    private void checkout(String member, String id) throws Exception {
        var purchase = new LinkedHashMap<String, Object>();
        purchase.put("source", "CART");
        purchase.put("settlementMode", "CASH");
        purchase.put("addressId", "39811");
        purchase.put("items", List.of(boxes(2)));
        var quote = call(member, "POST", ORDERS + "/quote", purchase, null, 200);
        money(quote, "goodsAmount", "264");
        money(quote, "payableAmount", "264");
        money(quote, "discountAmount", "0");
        assertThat(quote.at("/items/0/defaultWarehouseCode").asString()).isEqualTo("QA-CART-HQ");
        purchase.put("quoteToken", quote.get("quoteToken").asString());
        var order = call(member, "POST", ORDERS, purchase, "order", 201);
        money(order, "payableAmount", "264");
        assertThat(call(member, "POST", ORDERS, purchase, "order", 200)).isEqualTo(order);
        var after = get(member).at("/items/1");
        assertThat(after.get("version").asString()).isEqualTo("5");
        assertThat(after.get("quantity").asInt()).isEqualTo(2);
        assertThat(after.get("baseUnitQuantity").asInt()).isEqualTo(24);
        patch(member, List.of(Map.of("itemId", id, "version", "4", "quantity", 4)), 409);
        call(member, "DELETE", ITEMS + "/" + id + "?version=4", null, null, 409);
    }

    private void clubs(String member, String other) throws Exception {
        jdbc.update("""
                INSERT INTO customer_club(id,club_code,name)
                VALUES (39860,'QA-CART-A','采购甲店'),(39861,'QA-CART-B','采购乙店')
                """);
        jdbc.update("""
                INSERT INTO customer_club_purchase_role(id,club_id,user_id,role_type,member_name,member_phone,effective_at)
                VALUES (39871,39860,39801,'MANAGER','采购会员','13800000081',UTC_TIMESTAMP(6)-INTERVAL 1 DAY),
                       (39872,39861,39801,'MANAGER','采购会员','13800000081',UTC_TIMESTAMP(6)-INTERVAL 1 DAY),
                       (39873,39860,39802,'OWNER','采购负责人','13800000082',UTC_TIMESTAMP(6)-INTERVAL 1 DAY)
                """);
        call(member, "GET", CART, null, null, 400);
        call(member, "DELETE", CART, null, null, 400);
        var first = call(member, "POST", ITEMS + "?clubId=39860", boxes(2), "first", 200);
        assertThat(first.get("clubId").asString()).isEqualTo("39860");
        call(member, "POST", ITEMS + "?clubId=39861", boxes(3), "second", 200);
        assertThat(get(other).get("items").size()).isZero();
        call(other, "POST", ITEMS, boxes(4), "first", 200);
        call(member, "DELETE", CART + "?clubId=39860", null, null, 204);
        assertThat(call(member, "GET", CART + "?clubId=39860", null, null, 200).get("items").size()).isZero();
        assertThat(get(other).at("/items/0/quantity").asInt()).isEqualTo(4);
        assertThat(call(member, "GET", CART + "?clubId=39861", null, null, 200)
                .at("/items/0/quantity").asInt()).isEqualTo(3);
        jdbc.update("UPDATE customer_club_purchase_role SET deleted=1 WHERE user_id=39801");
        assertThat(get(member).at("/items/0/quantity").asInt()).isEqualTo(2);
        call(member, "DELETE", CART + "?clubId=39861", null, null, 404);
        call(member, "DELETE", CART, null, null, 204);
        assertThat(get(member).get("items").size()).isZero();
    }

    private static Map<String, Object> boxes(Number quantity) {
        return Map.of("offerId", CASE, "skuCode", "CHECK-A", "quantity", quantity);
    }

    private static void money(JsonNode node, String field, String value) {
        assertThat(new BigDecimal(node.get(field).asString())).isEqualByComparingTo(value);
    }

    private String token(long id) {
        byte[] opaque = new byte[32];
        new SecureRandom().nextBytes(opaque);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(opaque);
        tokens.opsForValue().set("rigour:mall:auth:mini:token:" + token, id + "|1", Duration.ofMinutes(20));
        return token;
    }

    private JsonNode get(String token) throws Exception {
        return call(token, "GET", CART, null, null, 200);
    }

    private JsonNode patch(String token, List<?> items, int expected) throws Exception {
        return call(token, "PATCH", ITEMS, Map.of("items", items), null, expected);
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
                VALUES (39801,'QA-CART-MEMBER','采购会员','13800000081',UTC_TIMESTAMP(6)),
                       (39802,'QA-CART-OWNER','采购负责人','13800000082',UTC_TIMESTAMP(6)),
                       (39803,'QA-CART-GUEST','未核验会员',NULL,NULL)
                """);
        jdbc.update("""
                INSERT INTO customer_user_address(id,user_id,receiver_name,receiver_phone,province_code,city_code,district_code,detail_address)
                VALUES (39811,39801,'收货人','13800000081','410000','410300','410311','采购单收货地址')
                """);
        jdbc.update("INSERT INTO iam_unit(id,code,name,kind) VALUES (39812,'QA-CART-HQ','总部仓','WAREHOUSE')");
        jdbc.update("""
                INSERT INTO supply_warehouse(id,warehouse_code,name,warehouse_type,iam_unit_id,province_code,city_code,status)
                VALUES (39813,'QA-CART-HQ','总部仓','HQ',39812,'410000','410100','ENABLED')
                """);
        jdbc.update("INSERT INTO trade_policy_version(id,policy_version,pay_timeout_minutes,effective_at) VALUES (39814,'CART',30,'2025-01-01')");
        jdbc.update("UPDATE catalog_sku SET sale_uom='BOX', min_sale_qty=2 WHERE sku_code='CHECK-A'");
        jdbc.update("UPDATE catalog_sku SET sale_uom='PIECE', min_sale_qty=1 WHERE sku_code='CHECK-B'");
        jdbc.update("""
                INSERT INTO catalog_listing(id,sale_product_no,channel_code,product_code,sku_code,display_title,sale_price,
                    status,sale_unit_mode,box_qty,case_pack_qty,description,first_published_at,published_at)
                VALUES (39815,?,'MINI_PROGRAM','CHECK-GOODS','CHECK-A','标准装',10,'ON_SALE','CASE',12,12,'整箱',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (39816,?,'MINI_PROGRAM','CHECK-GOODS','CHECK-B','小包装',10,'ON_SALE','SINGLE',1,10,'单件',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, CASE, PIECE);
        jdbc.update("""
                INSERT INTO catalog_cash_discount_rule
                    (id,rule_code,name,province_codes_json,city_codes_json,min_order_amount,
                     sales_min_rate_bps,sales_max_rate_bps,valid_from,valid_to,enabled)
                VALUES (39817,'CD39817','全国销售授权',NULL,NULL,100,9000,9900,'2025-01-01','2099-01-01',1),
                       (39818,'CD39818','洛阳销售授权',JSON_ARRAY('410000'),JSON_ARRAY('410300'),240,
                        7000,8000,'2025-01-01','2099-01-01',1)
                """);
        jdbc.update("""
                INSERT INTO catalog_promo_gift_rule(id,rule_no,channel_code,rule_type,rule_name,rule_status,min_order_amount,enabled,activated_time)
                VALUES (39819,'MZ39819','MINI_PROGRAM','PRODUCT_GIFT','折前满额赠','ACTIVE',250,1,'2025-01-01')
                """);
        jdbc.update("""
                INSERT INTO catalog_promo_gift_rule_item(id,rule_no,item_role,sku_code,quantity,unit_mode,pack_qty)
                VALUES (39820,'MZ39819','CONDITION','CHECK-A',2,'CASE',12),
                       (39821,'MZ39819','GIFT','CHECK-B',1,'SINGLE',1)
                """);
    }
}
