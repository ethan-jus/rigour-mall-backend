package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.usecase.trade.MiniMemberOrders;
import com.rigour.mall.usecase.trade.OrderFulfillmentRelease;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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

/** 通过真实数据库和后台 HTTP 核验受保护的订单编辑、导出、删除及规则维护。 */
@Testcontainers
@ActiveProfiles("local")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminOrderOperationsWorkflowTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");
    @Container static final GenericContainer<?> redis = new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final String ORDERS = "/api/admin/v1/trade/orders";
    private static final String RULES = "/api/admin/v1/trade/order-cash-discount-rules";
    private static final String SINGLE = ORDERS + "/DD39511";
    private static final String BLOCKED = ORDERS + "/DD39512";

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("mall.dev.username", () -> "qa-admin-order-operations");
        properties.add("mall.dev.password", () -> PASSWORD);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired MiniMemberOrders members;
    @Autowired OrderFulfillmentRelease releases;
    @Autowired ObjectMapper json;
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void protectsAndPersistsExportAdjustRestoreAndRemoval() throws Exception {
        seed();
        String token = body(200, send("POST", "/api/admin/v1/auth/login", null, null,
                Map.of("username", "qa-admin-order-operations", "password", PASSWORD))).get("accessToken").asString();

        var activeRule = configureSalesDiscount(token);
        String ruleId = activeRule.get("id").asString();
        var firstPage = body(200, send("GET", ORDERS + "?keyword=DD3951", token, null, null));
        assertThat(firstPage.at("/stats/waitingCashOrderCount").asInt()).isEqualTo(2);
        var editable = body(200, send("GET", SINGLE, token, null, null));
        assertThat(editable.at("/salesDiscount/eligible").asBoolean()).isTrue();
        assertThat(editable.at("/salesDiscount/options/0/ruleId").asString()).isEqualTo(ruleId);
        assertThat(editable.at("/salesDiscount/options").valueStream().map(o -> o.get("rateBps").asInt()))
                .containsExactly(9100, 9200, 9300, 9400, 9500, 9600, 9700);
        for (int rate : List.of(7000, 8000)) {
            body(409, send("POST", SINGLE + "/price-adjustments", token, "outside-auth-" + rate,
                    Map.of("version", 1, "action", "APPLY", "ruleId", ruleId, "rateBps", rate)));
        }
        var outside = body(409, send("POST", SINGLE + "/price-adjustments", token, "outside-sales-brackets",
                Map.of("version", 1, "action", "APPLY", "ruleId", ruleId, "rateBps", 9000)));
        body(409, send("POST", SINGLE + "/price-adjustments", token, "wrong-step",
                Map.of("version", 1, "action", "APPLY", "ruleId", ruleId, "rateBps", 9150)));
        assertThat(outside.get("reasonCode").isString()).isTrue();
        assertThat(outside.get("reasonCode").asString()).isEqualTo("71000080");
        assertThat(outside.get("code").asString()).isEqualTo("STATE_CONFLICT");
        assertThat(outside.get("detail").asString()).contains("从可用档位中选择折扣");
        assertThat(body(200, send("GET", BLOCKED, token, null, null)).at("/salesDiscount/eligible").asBoolean()).isFalse();
        assertThat(body(200, send("GET", BLOCKED, token, null, null)).at("/receivable/receivableNo").asString())
                .isEqualTo("AR39551");
        assertThat(editable.at("/salesDiscount/currentRateBps").asInt()).isEqualTo(8000);
        assertThat(editable.at("/salesDiscount/options/0/minOrderAmount").asInt()).isEqualTo(100);
        assertThat(editable.at("/salesDiscount/history").size()).isZero();
        var apply = Map.of("version", 1, "action", "APPLY", "ruleId", ruleId, "rateBps", 9100, "reason", "测试销售调整");
        var blocked = body(409, send("POST", BLOCKED + "/price-adjustments", token, "blocked-adjust", apply));
        assertThat(blocked.get("reasonCode").isString()).isTrue();
        assertThat(blocked.get("reasonCode").asString()).isEqualTo("71000079");
        assertThat(blocked.get("detail").asString())
                .isEqualTo("订单已有关联业务，不能调价，请核对下单授权、支付或履约等记录")
                .isEqualTo(body(200, send("GET", BLOCKED, token, null, null)).at("/salesDiscount/reason").asString());
        assertThat(send("DELETE", BLOCKED + "?version=1", token, "blocked-delete", null).statusCode()).isEqualTo(409);

        body(404, send("POST", SINGLE.replace("/DD", "/dd") + "/price-adjustments", token, "wrong-case", apply));
        body(404, send("DELETE", SINGLE.replace("/DD", "/dd") + "?version=1", token, "delete-case", null));
        var adjusted = body(200, send("POST", SINGLE + "/price-adjustments", token, "apply", apply));
        assertThat(adjusted.get("discountSource").asString()).isEqualTo("SALES_OVERRIDE");
        assertThat(adjusted.get("pricingVersion").asInt()).isEqualTo(2);
        assertThat(new BigDecimal(adjusted.get("payableAmount").asString())).isEqualByComparingTo("139.50");
        assertThat(jdbc.queryForObject("SELECT receivable_amount FROM finance_receivable WHERE order_no='DD39511'",
                BigDecimal.class)).isEqualByComparingTo("139.50");
        var adjustedDetail = body(200, send("GET", SINGLE, token, null, null));
        var discount = adjustedDetail.get("salesDiscount");
        assertThat(discount.get("currentRateBps").asInt()).isEqualTo(9100);
        assertThat(discount.get("savedRuleCode")).isEqualTo(editable.at("/salesDiscount/options/0/ruleCode"));
        assertThat(discount.get("savedRuleName").asString()).isEqualTo("验收·洛阳折扣");
        assertThat(discount.get("savedBy").asString()).isNotBlank();
        assertThat(discount.at("/history/0/beforeRateBps").asInt()).isEqualTo(8000);
        assertThat(discount.at("/history/0/afterRateBps").asInt()).isEqualTo(9100);
        assertThat(adjustedDetail.at("/salesDiscount/canRestore").asBoolean()).isTrue();
        assertThat(new BigDecimal(adjustedDetail.at("/salesDiscount/originalPayableAmount").asString())).isEqualByComparingTo("123.00");
        assertThat(body(200, send("POST", SINGLE + "/price-adjustments", token, "apply", apply))).isEqualTo(adjusted);
        assertThat(jdbc.queryForObject("SELECT SUM(line_payable_amount) FROM trade_order_item WHERE order_no='DD39511'",
                BigDecimal.class)).isEqualByComparingTo("136.50");
        assertThat(send("POST", SINGLE + "/price-adjustments", token, "stale", apply).statusCode()).isEqualTo(409);

        var listedExport = send("GET", ORDERS + "/export?keyword=DD39511", token, null, null);
        assertThat(listedExport.statusCode()).isEqualTo(200);
        assertThat(listedExport.headers().firstValue("X-Export-Count")).contains("1");
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(listedExport.body()))) {
            var sheet = workbook.getSheetAt(0);
            checkHeader(sheet, "订单编号", "下单俱乐部", "下单用户", "商品明细", "订单金额", "折扣",
                    "应付金额", "发货仓", "订单状态", "支付方式", "支付状态", "发票", "账期预警");
            assertThat(sheet.getLastRowNum()).isEqualTo(1);
            var row = sheet.getRow(1);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("DD39511");
            assertThat(row.getCell(1).getStringCellValue()).isEmpty();
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("验收订单买家");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("测试巧粉 等 2 项");
            assertThat(row.getCell(4).getNumericCellValue()).isEqualTo(150);
            assertThat(row.getCell(5).getNumericCellValue()).isEqualTo(9.1);
            assertThat(row.getCell(6).getNumericCellValue()).isEqualTo(139.50);
            assertThat(row.getCell(8).getStringCellValue()).isEqualTo("—");
            assertThat(row.getCell(9).getStringCellValue()).isEqualTo("现金支付");
            assertThat(row.getCell(10).getStringCellValue()).isEqualTo("待支付");
            assertThat(row.getCell(11).getStringCellValue()).isEqualTo("未申请");
            assertThat(row.getCell(12).getStringCellValue()).isEqualTo("—");
        }
        var itemExport = send("GET", ORDERS + "/export?orderNo=DD39511", token, null, null);
        assertThat(itemExport.statusCode()).isEqualTo(200);
        assertThat(itemExport.headers().firstValue("X-Export-Count")).contains("2");
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(itemExport.body()))) {
            var sheet = workbook.getSheetAt(0);
            checkHeader(sheet, "订单编号", "商品名称", "商品编码", "SKU", "规格", "品类", "供应商", "单价", "数量", "折扣", "小计", "发货仓");
            assertThat(sheet.getLastRowNum()).isEqualTo(3);
            var row = sheet.getRow(1);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("DD39511");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("测试巧粉");
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("QA-SPU-1");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("QA-SKU-1");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("测试规格");
            assertThat(row.getCell(7).getNumericCellValue()).isEqualTo(50);
            assertThat(row.getCell(8).getNumericCellValue()).isEqualTo(2);
            assertThat(new DataFormatter(java.util.Locale.CHINA).formatCellValue(row.getCell(9))).isEqualTo("9.1 折");
            // 货款 136.50，运费 3.00。合计应付不能按明细小计求和。
            assertThat(row.getCell(10).getNumericCellValue() + sheet.getRow(2).getCell(10).getNumericCellValue())
                    .isEqualTo(136.50);
            assertThat(sheet.getRow(3).getCell(0).getStringCellValue()).isEqualTo("合计（应付）");
            assertThat(sheet.getRow(3).getCell(10).getNumericCellValue()).isEqualTo(139.50);
        }

        // 停用授权只收回改价档位，订单与应收保留已保存的价格，仍可恢复首版。
        var stopped = body(200, send("PATCH", RULES + "/" + ruleId + "/status", token, "cash-stop",
                Map.of("version", activeRule.get("version").asInt(), "enabled", false)));
        var frozen = body(200, send("GET", SINGLE, token, null, null));
        assertThat(frozen.at("/salesDiscount/options").size()).isZero();
        assertThat(frozen.at("/salesDiscount/canRestore").asBoolean()).isTrue();
        assertThat(frozen.at("/salesDiscount/currentRateBps").asInt()).isEqualTo(9100);
        body(409, send("POST", SINGLE + "/price-adjustments", token, "retracted-rule",
                Map.of("version", 2, "action", "APPLY", "ruleId", ruleId, "rateBps", 9200)));
        assertStoredPrice(2, "139.50");
        var restored = body(200, send("POST", SINGLE + "/price-adjustments", token, "restore", Map.of("version", 2, "action", "RESTORE")));
        assertThat(restored.get("discountSource").asString()).isEqualTo("CASH_DEFAULT");
        assertThat(new BigDecimal(restored.get("payableAmount").asString())).isEqualByComparingTo("123.00");
        assertThat(jdbc.queryForObject("SELECT receivable_amount FROM finance_receivable WHERE order_no='DD39511'",
                BigDecimal.class)).isEqualByComparingTo("123.00");
        var history = body(200, send("GET", SINGLE, token, null, null)).get("salesDiscount");
        assertThat(history.get("savedRuleCode").isNull()).isTrue();
        assertThat(history.at("/history/0/action").asString()).isEqualTo("SALES_RESTORE");
        assertThat(history.at("/history/1/action").asString()).isEqualTo("SALES_ADJUST");
        assertThat(history.at("/history/0/beforePayableAmount").asDouble()).isEqualTo(139.5);
        assertThat(history.at("/history/0/afterPayableAmount").asDouble()).isEqualTo(123.0);
        assertThat(send("DELETE", SINGLE + "?version=3", token, "delete", null).statusCode()).isEqualTo(204);
        assertThat(send("DELETE", SINGLE + "?version=3", token, "delete", null).statusCode()).isEqualTo(204);
        assertThat(send("GET", SINGLE, token, null, null).statusCode()).isEqualTo(404);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM finance_receivable WHERE order_no='DD39511'
                AND deleted=1 AND status='CLOSED' AND version=4
                """, Long.class)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order_price_version WHERE order_no='DD39511'",
                Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order o
                JOIN trade_order_price_version p ON p.order_no=o.order_no AND p.version_no=o.current_price_version_no
                JOIN trade_order_price_version s ON s.order_no=o.order_no AND s.version_no=2
                JOIN catalog_cash_discount_rule r ON r.rule_code=s.sales_rule_code AND r.id=?
                JOIN trade_order_status_log l ON l.order_no=o.order_no AND l.to_status='CLOSED'
                WHERE o.id=39511 AND p.version_no=3 AND p.sales_rule_code IS NULL
                """, Integer.class, Long.parseLong(ruleId))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT deleted FROM trade_order WHERE id=39511", Integer.class)).isEqualTo(1);
        // 后台删单后收到扣款，通知、补偿与重放共用同一笔人工核对，原单不可见且不产生核销或派仓。
        jdbc.update("""
                INSERT INTO finance_payment_txn
                    (id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                VALUES (39598,'ZF39598','DD39511','WECHAT','WX-DELETED-39511',123,'SUCCEEDED',UTC_TIMESTAMP(6),3)
                """);
        assertThat(releases.releaseCash("DD39511", "WX-DELETED-39511")).isFalse();
        releases.reviewClosedCash("DD39511", "WX-DELETED-39511");
        assertThat(releases.releaseCash("DD39511", "WX-DELETED-39511")).isFalse();
        assertThat(send("GET", SINGLE, token, null, null).statusCode()).isEqualTo(404);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_admin_request WHERE action_code='REVIEW_CLOSED_PAYMENT'
                AND request_key='ZF39598' AND JSON_UNQUOTE(result_json)='DD39511'
                """, Integer.class)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_admin_request WHERE request_key='DD39511'
                AND action_code IN ('RELEASE_ORDER','CREATE_FULFILLMENT')
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt WHERE bank_serial_no='WX-DELETED-39511'",
                Integer.class)).isZero();

        assertThat(send("DELETE", RULES + "/" + ruleId + "?version=" + stopped.get("version").asInt(),
                token, "cash-delete", null).statusCode()).isEqualTo(204);
        assertThat(send("GET", RULES + "/" + ruleId, token, null, null).statusCode()).isEqualTo(404);
        verifyRoundedDiscount(token);
    }

    private void verifyRoundedDiscount(String staff) throws Exception {
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,discount_amount,
                    payable_amount,status,current_price_version_no,freight_amount,paid_at)
                VALUES (39513,'DD39513','CLUB','CASH','QA-ADMIN-BUYER','QA-CLUB',0.01,0,0.01,'TO_SHIP',1,0,UTC_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO trade_order_price_version
                    (id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (39533,'DD39513',1,'SYSTEM_QUOTE',0.01,0.9500,0.01)
                """);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,spu_name_snapshot,sku_spec_snapshot,
                    ordered_qty,unit_price,line_payable_amount,line_discount_amount,sku_code)
                VALUES (39543,'DD39513','SAL39543','QA-SPU-3','低价测试','标准',1,0.01,0.01,0,'QA-SKU-3')
                """);
        var row = body(200, send("GET", ORDERS + "?keyword=DD39513", staff, null, null)).at("/items/0");
        assertThat(row.get("discountSource").asString()).isEqualTo("CASH_DEFAULT");
        assertThat(row.get("discountRateBps").asInt()).isEqualTo(9500);
        var detail = body(200, send("GET", ORDERS + "/DD39513", staff, null, null));
        assertThat(detail.at("/items/0/discountRateBps").asInt()).isEqualTo(9500);
        assertThat(detail.at("/salesDiscount/currentRateBps").asInt()).isEqualTo(9500);
        assertThat(detail.at("/amounts/discountAmount").asDouble()).isZero();
        assertThat(detail.at("/amounts/payableAmount").asDouble()).isEqualTo(0.01);
        var miniList = members.page(39501, false, null, "DD39513", null, null, null, 1, 10);
        assertThat(miniList.items().getFirst().discountSource()).isEqualTo("CASH_DEFAULT");
        var mini = members.detail(39501, "DD39513");
        assertThat(mini.order().discountSource()).isEqualTo("CASH_DEFAULT");
        assertThat(mini.discountRate()).isEqualByComparingTo("0.95");
        assertThat(mini.discountAmount()).isZero();
        assertThat(mini.order().payableAmount()).isEqualByComparingTo("0.01");
        for (String query : List.of("keyword", "orderNo")) {
            var response = send("GET", ORDERS + "/export?" + query + "=DD39513", staff, null, null);
            assertThat(response.statusCode()).isEqualTo(200);
            try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(response.body()))) {
                var first = workbook.getSheetAt(0).getRow(1);
                assertThat(first.getCell(query.equals("keyword") ? 5 : 9).getNumericCellValue()).isEqualTo(9.5);
            }
        }
        jdbc.update("UPDATE trade_order_price_version SET discount_rate=NULL WHERE id=39533");
        var full = body(200, send("GET", ORDERS + "?keyword=DD39513", staff, null, null)).at("/items/0");
        assertThat(full.get("discountSource").asString()).isEqualTo("NONE");
    }

    private JsonNode configureSalesDiscount(String token) throws Exception {
        var ruleDraft = new LinkedHashMap<String, Object>();
        ruleDraft.put("ruleName", "验收·洛阳销售折扣");
        ruleDraft.put("provinceCodes", List.of("410000"));
        ruleDraft.put("cityCodes", List.of("410300"));
        ruleDraft.put("minOrderAmount", 100);
        ruleDraft.put("salesMinRateBps", 9100);
        ruleDraft.put("salesMaxRateBps", 9700);
        ruleDraft.put("validFrom", "2025-01-01T00:00:00Z");
        ruleDraft.put("validTo", "2099-01-01T00:00:00Z");
        ruleDraft.put("enabled", true);
        var obsolete = new LinkedHashMap<>(ruleDraft);
        obsolete.put("discountRateBps", 8000);
        var cashAuto = body(400, send("POST", RULES, token, "cash-auto-create", obsolete));
        assertThat(cashAuto.path("reasonCode").asString()).isEqualTo("71000222");
        assertThat(cashAuto.at("/errors/0/field").asString()).isEqualTo("discountRateBps");
        var missing = new LinkedHashMap<>(ruleDraft);
        missing.remove("salesMinRateBps");
        var missingMin = body(400, send("POST", RULES, token, "cash-missing-min", missing));
        assertThat(missingMin.at("/errors/0/field").asString()).isEqualTo("salesMinRateBps");
        missing.remove("salesMaxRateBps");
        body(400, send("POST", RULES, token, "cash-missing-both", missing));
        for (int min : List.of(900, 9150, 9800)) {
            var invalid = new LinkedHashMap<>(ruleDraft);
            invalid.put("salesMinRateBps", min);
            assertThat(send("POST", RULES, token, "cash-invalid-min-" + min, invalid).statusCode()).isEqualTo(400);
        }
        var invalid = new LinkedHashMap<>(ruleDraft);
        invalid.put("salesMaxRateBps", 10100);
        assertThat(send("POST", RULES, token, "cash-invalid-max", invalid).statusCode()).isEqualTo(400);
        invalid.remove("salesMaxRateBps");
        var missingMax = body(400, send("POST", RULES, token, "cash-missing-max", invalid));
        assertThat(missingMax.at("/errors/0/field").asString()).isEqualTo("salesMaxRateBps");
        assertThat(missingMax.get("detail").asString()).contains("最低和最高折扣必须同时填写");
        invalid = new LinkedHashMap<>(ruleDraft);
        invalid.remove("validTo");
        assertThat(send("POST", RULES, token, "cash-no-expiry", invalid).statusCode()).isEqualTo(400);
        invalid = new LinkedHashMap<>(ruleDraft);
        invalid.put("minOrderAmount", 0);
        assertThat(send("POST", RULES, token, "cash-zero-minimum", invalid).statusCode()).isEqualTo(400);
        var unknownProvince = new LinkedHashMap<>(ruleDraft);
        unknownProvince.put("provinceCodes", List.of("990000"));
        unknownProvince.put("cityCodes", List.of());
        assertThat(send("POST", RULES, token, "cash-unknown-province", unknownProvince).statusCode()).isEqualTo(400);
        var unknownCity = new LinkedHashMap<>(ruleDraft);
        unknownCity.put("cityCodes", List.of("419900"));
        assertThat(send("POST", RULES, token, "cash-unknown-city", unknownCity).statusCode()).isEqualTo(400);
        var suppliedCode = new LinkedHashMap<>(ruleDraft);
        suppliedCode.put("ruleCode", "CD123");
        var rejected = body(400, send("POST", RULES, token, "cash-custom-code", suppliedCode));
        assertThat(rejected.at("/errors/0/field").asString()).isEqualTo("ruleCode");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM catalog_cash_discount_rule WHERE rule_code='CD123'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM catalog_cash_discount_rule WHERE name=?",
                Integer.class, ruleDraft.get("ruleName"))).isZero();
        ruleDraft.put("ruleCode", "");
        var firstRule = body(201, send("POST", RULES, token, "cash-create", ruleDraft));
        String ruleId = firstRule.get("id").asString();
        assertThat(firstRule.get("ruleCode").asString()).isEqualTo("CD" + ruleId);
        assertThat(body(201, send("POST", RULES, token, "cash-create", ruleDraft))).isEqualTo(firstRule);
        assertThat(firstRule.get("enabled").asBoolean()).isFalse();
        assertThat(firstRule.get("salesMinRateBps").asInt()).isEqualTo(9100);
        assertThat(firstRule.get("salesMaxRateBps").asInt()).isEqualTo(9700);
        assertThat(firstRule.has("discountRateBps")).isFalse();
        var listing = body(200, send("GET", RULES + "?name=洛阳", token, null, null));
        assertThat(listing.get("activeCount").asInt()).isZero();
        assertThat(listing.at("/items/0")).isEqualTo(firstRule);
        verifyRuleCountsAndSalesWindows(token, ruleDraft, ruleId);
        assertStoredPrice(1, "123.00");
        assertNoSalesDiscount(token, "暂无已生效");
        assertThat(body(200, send("GET", RULES + "/regions", token, null, null)).isArray()).isTrue();
        assertThat(body(200, send("GET", RULES + "/" + ruleId, token, null, null))
                .at("/cityCodes/0").asString()).isEqualTo("410300");
        var editRule = new LinkedHashMap<>(ruleDraft);
        editRule.put("version", 1);
        editRule.put("ruleName", "验收·洛阳折扣");
        var withAutomatic = new LinkedHashMap<>(editRule);
        withAutomatic.put("discountRateBps", 10000);
        var cashAutoUpdate = body(400, send("PUT", RULES + "/" + ruleId, token, "cash-auto-update", withAutomatic));
        assertThat(cashAutoUpdate.path("reasonCode").asString()).isEqualTo("71000222");
        assertThat(cashAutoUpdate.at("/errors/0/field").asString()).isEqualTo("discountRateBps");
        assertThat(body(200, send("GET", RULES + "/" + ruleId, token, null, null))).isEqualTo(firstRule);
        var wrongParent = new LinkedHashMap<>(editRule);
        wrongParent.put("cityCodes", List.of("440100"));
        assertThat(send("PUT", RULES + "/" + ruleId, token, "cash-wrong-parent", wrongParent).statusCode()).isEqualTo(400);
        jdbc.update("UPDATE sys_region SET enabled=0 WHERE region_code='410300'");
        assertThat(send("PUT", RULES + "/" + ruleId, token, "cash-disabled-city", editRule).statusCode()).isEqualTo(400);
        assertThat(body(201, send("POST", RULES, token, "cash-create", ruleDraft))).isEqualTo(firstRule);
        String path = RULES + "/" + ruleId;
        assertThat(send("PATCH", path + "/status", token, "cash-disabled-start",
                Map.of("version", 1, "enabled", true)).statusCode()).isEqualTo(400);
        jdbc.update("UPDATE sys_region SET enabled=1 WHERE region_code='410300'");

        // 销售调整完全按规则授权区间，允许低于原 9.5 折下限。
        editRule.put("salesMaxRateBps", 9200);
        var edited = body(200, send("PUT", path, token, "cash-edit", editRule));
        assertThat(edited.get("enabled").asBoolean()).isFalse();
        assertThat(edited.get("version").asInt()).isEqualTo(2);
        var started = body(200, send("PATCH", path + "/status", token, "cash-start", Map.of("version", 2, "enabled", true)));
        assertThat(started.get("enabled").asBoolean()).isTrue();
        assertThat(started.has("discountRateBps")).isFalse();
        assertStoredPrice(1, "123.00");
        assertThat(body(200, send("GET", RULES + "?name=洛阳", token, null, null)).get("activeCount").asInt()).isEqualTo(1);
        var narrow = body(200, send("GET", SINGLE, token, null, null));
        assertThat(narrow.at("/salesDiscount/options").valueStream().map(o -> o.get("rateBps").asInt()))
                .containsExactly(9100, 9200);

        // 多省份仅覆盖部分城市。订单收货地洛阳未选时，不能仅凭命中河南省放行。
        editRule.put("version", 3);
        editRule.put("enabled", false);
        editRule.put("provinceCodes", List.of("110000", "410000", "610000"));
        editRule.put("cityCodes", List.of("110100", "410100", "610100"));
        editRule.put("salesMinRateBps", 1000);
        editRule.put("salesMaxRateBps", 10000);
        var partial = body(200, send("PUT", path, token, "cash-partial", editRule));
        assertThat(partial.get("enabled").asBoolean()).isTrue();
        assertNoSalesDiscount(token, "收货地区");

        // 兼容原省内全选的空市列表，完整 1 至 10 折授权每 0.1 折一个销售档位。
        editRule.put("version", 4);
        editRule.put("cityCodes", List.of());
        body(200, send("PUT", path, token, "cash-all-cities", editRule));
        var full = body(200, send("GET", SINGLE, token, null, null));
        assertThat(full.at("/salesDiscount/options").valueStream().map(o -> o.get("rateBps").asInt()))
                .containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(10, 100).map(i -> i * 100).boxed().toList());
        editRule.put("version", 5);
        editRule.put("cityCodes", List.of("110100", "410300", "610100"));
        editRule.put("salesMinRateBps", 9100);
        editRule.put("salesMaxRateBps", 9700);
        var active = body(200, send("PUT", path, token, "cash-luoyang", editRule));
        var saved = body(200, send("GET", path, token, null, null));
        assertThat(saved).isEqualTo(active);
        assertThat(saved.has("discountRateBps")).isFalse();
        assertStoredPrice(1, "123.00");
        assertThat(saved.get("provinceCodes").valueStream().map(JsonNode::asString))
                .containsExactly("110000", "410000", "610000");
        assertThat(saved.get("cityCodes").valueStream().map(JsonNode::asString))
                .containsExactly("110100", "410300", "610100");
        return saved;
    }

    private void verifyRuleCountsAndSalesWindows(String token, Map<String, Object> draft, String disabledId)
            throws Exception {
        String expired = enableDatedRule(token, draft, "已过期", "2020-01-01", "2021-01-01");
        String future = enableDatedRule(token, draft, "未开始", "2097-01-01", "2098-01-01");

        // 按开始时间倒序。即使当前页只有停用行，表头仍汇总同一筛选下所有页的开关。
        assertRulePage(token, "name=验收&page=1&size=1", 3, 2, future);
        assertRulePage(token, "name=验收&page=2&size=1", 3, 2, disabledId);
        assertRulePage(token, "name=验收&page=3&size=1", 3, 2, expired);
        assertRulePage(token, "enabled=true", 2, 2, future, expired);
        assertRulePage(token, "enabled=false", 1, 0, disabledId);
        assertRulePage(token, "name=已过期&enabled=true", 1, 1, expired);
        assertRulePage(token, "name=未开始&enabled=false", 0, 0);
        assertRulePage(token, "name=不存在的规则", 0, 0);

        assertNoSalesDiscount(token, "暂无已生效");
        for (String id : List.of(expired, future)) {
            body(409, send("POST", SINGLE + "/price-adjustments", token, "outside-period-" + id,
                    Map.of("version", 1, "action", "APPLY", "ruleId", id, "rateBps", 9100)));
        }
        assertStoredPrice(1, "123.00");
    }

    private String enableDatedRule(String token, Map<String, Object> draft, String name, String from, String to)
            throws Exception {
        var rule = new LinkedHashMap<>(draft);
        rule.put("ruleName", "验收·" + name);
        rule.put("validFrom", from + "T00:00:00Z");
        rule.put("validTo", to + "T00:00:00Z");
        var created = body(201, send("POST", RULES, token, "create-" + from, rule));
        String id = created.get("id").asString();
        var enabled = body(200, send("PATCH", RULES + "/" + id + "/status", token, "enable-" + from,
                Map.of("version", created.get("version").asInt(), "enabled", true)));
        assertThat(enabled.get("enabled").asBoolean()).isTrue();
        return id;
    }

    private void assertRulePage(String token, String query, int total, int active, String... ids) throws Exception {
        var result = body(200, send("GET", RULES + "?" + query, token, null, null));
        assertThat(result.get("total").asInt()).as(query).isEqualTo(total);
        assertThat(result.get("activeCount").asInt()).as(query).isEqualTo(active);
        assertThat(result.get("items").valueStream().map(row -> row.get("id").asString()))
                .as(query).containsExactly(ids);
    }

    private void assertStoredPrice(int version, String amount) {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order o
                JOIN trade_order_price_version p ON p.order_no=o.order_no AND p.version_no=o.current_price_version_no
                JOIN finance_receivable r ON r.order_no=o.order_no
                WHERE o.order_no='DD39511' AND p.version_no=? AND o.payable_amount=?
                    AND p.adjusted_amount=o.payable_amount AND r.receivable_amount=o.payable_amount
                    AND r.received_amount=0 AND r.deleted=0
                """, Integer.class, version, new BigDecimal(amount))).isOne();
    }

    private void assertNoSalesDiscount(String token, String reason) throws Exception {
        var detail = body(200, send("GET", SINGLE, token, null, null));
        assertThat(detail.at("/salesDiscount/eligible").asBoolean()).isFalse();
        assertThat(detail.at("/salesDiscount/options").size()).isZero();
        assertThat(detail.at("/salesDiscount/reason").asString()).contains(reason);
        assertThat(detail.at("/order/allowedActions").valueStream().map(JsonNode::asString))
                .doesNotContain("SET_SALES_DISCOUNT");
    }

    private HttpResponse<byte[]> send(String method, String path, String token, String key, Map<String, ?> body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(20));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        if (body != null) {
            request.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        } else {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private JsonNode body(int status, HttpResponse<byte[]> response) {
        assertThat(response.statusCode()).as("HTTP trace %s", response.headers().firstValue("X-Trace-Id")).isEqualTo(status);
        return json.readTree(response.body());
    }

    private static void checkHeader(XSSFSheet sheet, String... names) {
        var header = sheet.getRow(0);
        assertThat(IntStream.range(0, header.getLastCellNum()).mapToObj(i -> header.getCell(i).getStringCellValue()).toList())
                .containsExactly(names);
        var style = header.getCell(0).getCellStyle();
        assertThat(header.getHeightInPoints()).isEqualTo(18);
        assertThat(style.getFont().getBold()).isTrue();
        assertThat(style.getFillForegroundXSSFColor().getARGBHex()).isEqualTo("FFEFE9FF");
        assertThat(style.getFont().getXSSFColor().getARGBHex()).isEqualTo("FF3B2A6B");
        assertThat(style.getBorderBottom()).isEqualTo(BorderStyle.THIN);
        assertThat(sheet.getRow(1).getCell(11).getCellStyle().getBorderRight()).isEqualTo(BorderStyle.THIN);
    }

    private void seed() {
        jdbc.update("INSERT INTO identity_user (id,user_no,display_name) VALUES (39501,'QA-ADMIN-BUYER','验收订单买家')");
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,payable_amount,
                    status,pay_expire_at,current_price_version_no,freight_amount)
                VALUES (39511,'DD39511','PERSONAL','CASH','QA-ADMIN-BUYER',150,30,123,'PENDING_PAY',
                        UTC_TIMESTAMP(6) + INTERVAL 1 DAY,1,3),
                       (39512,'DD39512','PERSONAL','CASH','QA-ADMIN-BUYER',150,30,123,'PENDING_PAY',
                        UTC_TIMESTAMP(6) + INTERVAL 1 DAY,1,3)
                """);
        jdbc.update("""
                INSERT INTO trade_order_address_snapshot (id,order_no,receiver_name,receiver_phone,province_code,
                    city_code,district_code,detail_address)
                VALUES (39521,'DD39511','验收收件人','13800000000','410000','410300','410303','验收收货地址'),
                       (39522,'DD39512','验收收件人','13800000000','410000','410300','410303','验收收货地址')
                """);
        jdbc.update("""
                INSERT INTO trade_order_price_version (id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (39531,'DD39511',1,'SYSTEM_QUOTE',150,0.8000,123),(39532,'DD39512',1,'SYSTEM_QUOTE',150,0.8000,123)
                """);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,spu_name_snapshot,sku_spec_snapshot,
                    ordered_qty,unit_price,line_payable_amount,line_discount_amount,sku_code)
                VALUES (39541,'DD39511','SAL39541','QA-SPU-1','测试巧粉','测试规格',2,50,80,20,'QA-SKU-1'),
                       (39542,'DD39511','SAL39542','QA-SPU-2','测试擦拭布','测试规格',1,50,40,10,'QA-SKU-2')
                """);
        jdbc.update("""
                INSERT INTO finance_receivable (id,receivable_no,order_no,club_code,receivable_amount,received_amount,due_date)
                VALUES (39551,'AR39551','DD39512',NULL,123,0,'2026-12-30'),
                       (39552,'AR39552','DD39511',NULL,123,0,NULL)
                """);
    }
}
