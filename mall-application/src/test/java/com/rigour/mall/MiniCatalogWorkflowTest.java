package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** 使用真实目录、区划、库存和促销表，匿名 HTTP 访问不能依赖运营账号或会员会话。 */
class MiniCatalogWorkflowTest extends AdminHttpTestSupport {
    private static final String LARGE = "ZS8252";
    private static final String SMALL = "ZS8253";
    private final Browser shopper = new Browser();

    @Override
    protected URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + "/api/mini/v1/catalog/" + path);
    }

    @Test
    void stockSortBeforePagingAndSingleOfferEstimateMatchCheckoutRules() throws Exception {
        seed();
        String filter = "products?sort=HOT&categoryCode=CHECK&size=1&keyword="
                + URLEncoder.encode("台呢", StandardCharsets.UTF_8);
        var page = shopper.read(filter);
        assertThat(page.get("total").asLong()).isEqualTo(3);
        var first = page.at("/items/0");
        assertThat(first.get("saleProductNo").asString()).isEqualTo(LARGE);
        assertThat(first.at("/purchase/stockQuantity").asLong()).isEqualTo(3);
        assertThat(first.at("/purchase/minOrderQuantity").asInt()).isEqualTo(2);
        assertThat(first.at("/purchase/quantity").asInt()).isEqualTo(2);
        assertThat(first.at("/purchase/stockWarning").asBoolean()).isTrue();
        assertThat(first.at("/purchase/headquartersOnly").asBoolean()).isTrue();
        assertThat(first.at("/purchase/promotions")).isEmpty();
        assertMoney(first, "/purchase/cashAmount", "240.00");
        assertThat(first.toString()).doesNotContain("costPrice", "supplierCode", "warehouseCode", "skuId");
        assertThat(shopper.read(filter + "&page=2").at("/items/0/saleProductNo").asString()).isEqualTo(SMALL);
        assertThat(shopper.read(filter + "&page=3").at("/items/0/purchase/stockQuantity").isNull()).isTrue();
        var empty = shopper.read(filter + "&page=4");
        assertThat(empty.get("items")).isEmpty();
        assertThat(empty.get("total").asLong()).isEqualTo(3);
        assertThat(shopper.read("products?sort=PRICE_ASC").at("/items/0/saleProductNo").asString()).isEqualTo(SMALL);

        String detail = "products/" + LARGE;
        String local = detail + "?provinceCode=410000&cityCode=410300";
        var preview = shopper.read(local).get("purchase");
        assertMoney(preview, "/cashPrice", "120.00");
        assertMoney(preview, "/originalAmount", "240.00");
        assertMoney(preview, "/cashAmount", "240.00");
        assertMoney(preview, "/savedAmount", "0.00");

        // 全国和地区的销售授权都不改变商品估价。列表与详情只读取当前生效的基础折扣。
        jdbc.update("UPDATE credit_risk_policy SET cash_discount_enabled=1,cash_discount=8.25 WHERE policy_version='ORDER-WARNING'");
        assertMoney(shopper.read(filter), "/items/0/purchase/cashAmount", "198.00");
        assertMoney(shopper.read(local), "/purchase/cashAmount", "198.00");
        jdbc.update("UPDATE credit_risk_policy SET cash_discount=7.25 WHERE policy_version='ORDER-WARNING'");
        assertMoney(shopper.read(local), "/purchase/cashAmount", "174.00");
        jdbc.update("UPDATE credit_risk_policy SET cash_discount_enabled=0 WHERE policy_version='ORDER-WARNING'");
        assertMoney(shopper.read(filter), "/items/0/purchase/cashAmount", "240.00");

        assertThat(preview.at("/promotions/0/remainingQty").asInt()).isEqualTo(1);
        assertThat(preview.at("/promotions/0/eligible").asBoolean()).isFalse();
        var more = shopper.read(local + "&quantity=3").get("purchase");
        assertThat(more.at("/promotions/0/eligible").asBoolean()).isTrue();
        assertThat(more.at("/promotions/0/giftSkuCode").asString()).isEqualTo("CHECK-B");
        assertMoney(more, "/cashAmount", "360.00");
        assertMoney(more, "/promotions/0/minOrderAmount", "330.00");
        assertThat(more.at("/promotions/0/conditionSkuCode").asString()).isEqualTo("CHECK-A");
        assertThat(more.at("/promotions/0/conditionPackQty").asInt()).isEqualTo(12);
        assertThat(more.at("/promotions/0/requiredQty").asInt()).isEqualTo(3);
        assertThat(shopper.read(local + "&quantity=4").at("/purchase/promotions/0/purchasedQty").asInt()).isEqualTo(4);
        assertThat(shopper.get(local + "&quantity=1").statusCode()).isEqualTo(400);
        assertThat(shopper.get(detail + "?cityCode=410300").statusCode()).isEqualTo(400);
        assertThat(shopper.get(detail + "?provinceCode=440000&cityCode=410300").statusCode()).isEqualTo(400);

        // 10000 箱、每箱 100 件恰为单件货架最大起订数量。另一异常组合不能拖垮同页其他两款。
        jdbc.update("UPDATE catalog_sku SET sale_uom='BOX',min_sale_qty=10000,pieces_per_box=100 WHERE sku_code='CHECK-B'");
        assertThat(shopper.read("products/" + SMALL).at("/purchase/minOrderQuantity").asInt()).isEqualTo(1_000_000);
        jdbc.update("UPDATE catalog_sku SET pieces_per_box=101 WHERE sku_code='CHECK-B'");
        for (String query : new String[] {"products", "products?sort=PRICE_ASC", filter}) {
            assertThat(shopper.read(query).get("total").asInt()).isEqualTo(2);
        }
        assertThat(shopper.get("products/" + SMALL).statusCode()).isEqualTo(404);
        jdbc.update("UPDATE catalog_sku SET sale_uom='PIECE',min_sale_qty=2,pieces_per_box=10,"
                + "base_price=9999999999999999.99 WHERE sku_code='CHECK-B'");
        assertThat(shopper.read("products?sort=PRICE_ASC").get("total").asInt()).isEqualTo(2);
        assertThat(shopper.get("products/" + SMALL).statusCode()).isEqualTo(404);
        jdbc.update("UPDATE catalog_sku SET min_sale_qty=1 WHERE sku_code='CHECK-B'");
        assertThat(shopper.read(filter).get("total").asInt()).isEqualTo(3);
        // 异常规格不能占用热门分页位置，赠品也要按当前主档复核。零价仍可展示。
        jdbc.update("UPDATE catalog_sku SET min_sale_qty=0 WHERE sku_code='CHECK-B'");
        assertThat(shopper.read(filter).get("total").asLong()).isEqualTo(2);
        assertThat(shopper.get("products/" + SMALL).statusCode()).isEqualTo(404);
        assertThat(shopper.read(local).at("/purchase/promotions")).isEmpty();
        jdbc.update("UPDATE catalog_sku SET min_sale_qty=1, base_price=0 WHERE sku_code='CHECK-B'");
        assertThat(shopper.read("products/" + SMALL).get("buyable").asBoolean()).isFalse();
        jdbc.update("UPDATE catalog_sku SET base_price=10 WHERE sku_code='CHECK-B'");
        jdbc.update("UPDATE catalog_promo_gift_rule SET valid_to=UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE WHERE rule_no='MZ8263'");
        assertThat(shopper.read(local).at("/purchase/promotions")).isEmpty();

        // 父品类取消发布后，热门、详情和公开品类必须同步隐藏，不受之前的库存或现金估价影响。
        jdbc.update("UPDATE catalog_category SET published=0 WHERE code='CHECK-ROOT'");
        assertThat(shopper.read(filter).get("items")).isEmpty();
        assertThat(shopper.read("categories")).isEmpty();
        assertThat(shopper.get(detail).statusCode()).isEqualTo(404);
    }

    private static void assertMoney(JsonNode node, String path, String expected) {
        assertThat(new BigDecimal(node.at(path).asString())).isEqualByComparingTo(expected);
    }

    private void seed() {
        jdbc.update("""
                INSERT INTO catalog_category(id,code,name,level,status,published)
                VALUES (8250,'CHECK-ROOT','台呢',1,'ENABLED',1)
                """);
        jdbc.update("UPDATE catalog_category SET parent_code='CHECK-ROOT', level=2 WHERE code='CHECK'");
        jdbc.update("UPDATE catalog_sku SET sale_uom='BOX', min_sale_qty=2 WHERE sku_code='CHECK-A'");
        jdbc.update("""
                INSERT INTO catalog_sku(id,product_code,sku_code,spec_summary,base_price,pieces_per_box)
                VALUES (8251,'CHECK-GOODS','CHECK-C','无库存账',20,1)
                """);
        jdbc.update("""
                INSERT INTO catalog_listing
                    (id,sale_product_no,channel_code,product_code,sku_code,display_title,sale_price,
                     status,sale_unit_mode,box_qty,case_pack_qty,description,first_published_at,published_at)
                VALUES (8252,?,'MINI_PROGRAM','CHECK-GOODS','CHECK-A','整箱',10,'ON_SALE',
                        'CASE',12,12,'整箱售卖',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (8253,?,'MINI_PROGRAM','CHECK-GOODS','CHECK-B','单件',10,'ON_SALE',
                        'SINGLE',1,10,'按件售卖',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (8254,'ZS8254','MINI_PROGRAM','CHECK-GOODS','CHECK-C','单件待补',20,
                        'ON_SALE','SINGLE',1,1,'按件售卖',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, LARGE, SMALL);
        jdbc.update("""
                INSERT INTO supply_warehouse(id,warehouse_code,name,iam_unit_id,status)
                VALUES (8255,'CHECK-ACTIVE','启用仓',8255,'ENABLED'),(8256,'CHECK-ARCHIVE','停用仓',8256,'DISABLED')
                """);
        jdbc.update("""
                INSERT INTO supply_warehouse_inventory(id,warehouse_id,sku_id,available_qty,safety_stock_qty)
                VALUES (8257,8255,8101,38,40),(8258,8255,8102,2,1),(8259,8256,8102,3000,1)
                """);
        jdbc.update("""
                INSERT INTO supply_fulfillment_policy(id,policy_version,hq_only_categories_json,effective_at)
                VALUES (8260,'CHECK-HQ',JSON_ARRAY('CHECK-ROOT'),UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
        jdbc.update("""
                INSERT INTO catalog_cash_discount_rule
                    (id,rule_code,name,province_codes_json,city_codes_json,min_order_amount,
                     sales_min_rate_bps,sales_max_rate_bps,valid_from,valid_to,enabled)
                VALUES (8261,'CD8261','全国销售授权',NULL,NULL,100,9000,9900,'2025-01-01','2099-01-01',1),
                       (8262,'CD8262','洛阳销售授权',JSON_ARRAY('410000'),JSON_ARRAY('410300'),230,
                        7000,8000,'2025-01-01','2099-01-01',1)
                """);
        jdbc.update("""
                INSERT INTO catalog_promo_gift_rule
                    (id,rule_no,channel_code,rule_type,rule_name,rule_status,min_order_amount,enabled,activated_time)
                VALUES (8263,'MZ8263','MINI_PROGRAM','PRODUCT_GIFT','满三箱赠一卷','ACTIVE',330,1,'2025-01-01')
                """);
        jdbc.update("""
                INSERT INTO catalog_promo_gift_rule_item(id,rule_no,item_role,sku_code,quantity,unit_mode,pack_qty)
                VALUES (8264,'MZ8263','CONDITION','CHECK-A',3,'CASE',12),
                       (8265,'MZ8263','GIFT','CHECK-B',1,'SINGLE',1)
                """);
    }
}
