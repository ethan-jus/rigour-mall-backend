package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.supply.api.OrderWarehouseTask;
import com.rigour.mall.trade.api.TradeOrderAcceptances;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderShipments;
import com.rigour.mall.usecase.finance.InvoiceBlockReason;
import com.rigour.mall.usecase.trade.CashOrderExpiry;
import com.rigour.mall.usecase.trade.CashPaymentPreparation;
import com.rigour.mall.usecase.trade.WarehouseReminderDelivery;
import com.rigour.mall.usecase.trade.OrderFulfillmentDispatcher;
import com.rigour.mall.usecase.trade.OrderFulfillmentRelease;
import java.math.BigDecimal;
import java.time.Instant;
import org.mockito.ArgumentCaptor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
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
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 用真实 MySQL、Redis 和 HTTP 验证现金订单从确认到后台可查的交易闭环。 */
@Testcontainers
@ActiveProfiles("local")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"mall.trade.fulfillment.cron=-", "mall.trade.cash.expiry.cron=-"})
class MiniOrderCheckoutWorkflowTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");
    @Container static final GenericContainer<?> redis = new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);
    private static final String ORDERS = "/api/mini/v1/trade/orders";
    private static final String ADMIN_ORDERS = "/api/admin/v1/trade/orders";
    private static final String CASH_PASSWORD = UUID.randomUUID().toString();
    private static final String CASE_OFFER = "ZS39641";
    private static final String PIECE_OFFER = "ZS39642";
    private static final String GIFT_RULE = "MZ39651";
    private static final long BUYER = 39601L;
    private static final long OTHER_BUYER = 39602L;
    private static final long ADDRESS = 39611L;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("mall.dev.username", () -> "qa-checkout-admin");
        properties.add("mall.dev.password", () -> CASH_PASSWORD);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderFulfillmentRelease releases;
    @Autowired OrderFulfillmentDispatcher dispatcher;
    @Autowired TradeOrderAdministration orderCommands;
    @Autowired CashOrderExpiry expiry;
    @Autowired CashPaymentPreparation payments;
    @Autowired WarehouseReminderDelivery reminders;
    @MockitoBean WarehouseReminderDelivery.Channel reminderChannel;
    @MockitoBean CashOrderExpiry.Channel paymentChannel;
    @Autowired TradeOrderShipments shipments;
    @Autowired TradeOrderAcceptances acceptances;
    @Autowired TransactionTemplate tx;
    @MockitoBean OrderFulfillment warehouse;
    @MockitoSpyBean OrderSupplyReads routing;
    @Autowired ObjectMapper json;
    @Autowired StringRedisTemplate tokens;
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void personalAddressBookIsPrivateAndClubProfileIsReadOnly() throws Exception {
        jdbc.update("""
                INSERT INTO identity_user (id,user_no,display_name,verified_phone,phone_verified_at)
                VALUES (39501,'QA-ADDR-ONE','测试店长','13800000081',UTC_TIMESTAMP(6)),
                       (39502,'QA-ADDR-TWO','测试负责人','13800000082',UTC_TIMESTAMP(6))
                """);
        var member = tokenFor(39501);
        var other = tokenFor(39502);
        String base = "/api/mini/v1/addresses";
        String options = "/api/mini/v1/trade/order-address-options";
        var draft = Map.of("receiverName", "测试收件人", "receiverPhone", "13800000083", "provinceCode", "410000",
                "cityCode", "410300", "districtCode", "410311", "detailAddress", "示例路 1 号");
        body(401, send("POST", base, draft, null, null));
        var wrong = new LinkedHashMap<>(draft);
        wrong.put("cityCode", "410100");
        body(400, send("POST", base, wrong, member, null));
        var created = body(201, send("POST", base, draft, member, null));
        String id = created.get("addressId").asString();
        String path = base + "/" + id;
        assertThat(created.get("version").asString()).isEqualTo("1");
        var own = body(200, send("GET", options, null, member, null)).at("/items/0");
        assertThat(own.get("addressId").asString()).isEqualTo(id);
        assertThat(own.get("receiverPhone").asString()).isEqualTo("138****0083");
        assertThat(own.get("editable").asBoolean()).isTrue();
        assertThat(own.get("version").asString()).isEqualTo("1");
        assertThat(body(200, send("GET", options, null, other, null)).get("items").isEmpty()).isTrue();
        var patch = Map.of("version", "1", "detailAddress", "示例路 2 号");
        body(404, send("PATCH", path, patch, other, null));
        body(404, send("DELETE", path + "?version=1", null, other, null));
        body(400, send("PATCH", path, Map.of("version", "1", "receiverPhone", "138****0083"), member, null));
        body(400, send("PATCH", path, Map.of("version", "1", "districtCode", "110101"), member, null));
        assertThat(body(200, send("PATCH", path, patch, member, null)).get("version").asString()).isEqualTo("2");
        body(409, send("PATCH", path, patch, member, null));
        body(409, send("DELETE", path + "?version=1", null, member, null));
        jdbc.update("""
                INSERT INTO customer_club (id,club_code,name,province_code,city_code,district_code,detail_address)
                VALUES (39510,'QA-ADDR-CLUB','地址测试俱乐部','410000','410300','410311','门店路 1 号')
                """);
        jdbc.update("""
                INSERT INTO customer_club_purchase_role (id,club_id,user_id,role_type,member_name,member_phone,effective_at)
                VALUES (39511,39510,NULL,'MANAGER','测试店长','13800000081',UTC_TIMESTAMP(6)),
                       (39512,39510,39502,'OWNER','测试负责人','13800000082',UTC_TIMESTAMP(6))
                """);
        var combined = body(200, send("GET", options, null, member, null));
        assertThat(combined.get("items").size()).isEqualTo(2);
        assertThat(combined.at("/items/0/source").asString()).isEqualTo("CLUB_PROFILE");
        assertThat(combined.at("/items/0/isDefault").asBoolean()).isTrue();
        assertThat(combined.at("/items/0/editable").asBoolean()).isFalse();
        assertThat(combined.at("/items/0/receiverName").asString()).isEqualTo("测试店长");
        assertThat(combined.at("/items/0/detailAddress").asString()).isEqualTo("门店路 1 号");
        assertThat(combined.at("/items/1/isDefault").asBoolean()).isFalse();
        assertThat(combined.at("/items/1/source").asString()).isEqualTo("PERSONAL");
        assertThat(combined.at("/items/1/detailAddress").asString()).isEqualTo("示例路 2 号");
        assertThat(combined.at("/items/1/receiverPhone").asString()).isEqualTo("138****0083");
        var owner = body(200, send("GET", options, null, other, null));
        assertThat(owner.get("items").size()).isOne();
        assertThat(owner.at("/items/0/receiverName").asString()).isEqualTo("测试负责人");
        body(404, send("PATCH", base + "/39510", patch, member, null));
        body(404, send("DELETE", base + "/39510?version=1", null, member, null));
        assertThat(send("DELETE", path + "?version=2", null, member, null).statusCode()).isEqualTo(204);
        body(404, send("PATCH", path, patch, member, null));
        jdbc.update("""
                INSERT INTO customer_club_address
                    (id,club_id,receiver_name,receiver_phone,province_code,city_code,district_code,detail_address,is_default)
                VALUES (39513,39510,'测试店长','13800000081','410000','410300','410311','门店路 1 号',1)
                """);
        var deduplicated = body(200, send("GET", options + "?clubId=39510", null, member, null)).get("items");
        assertThat(deduplicated.size()).isOne();
        assertThat(deduplicated.get(0)).isEqualTo(combined.at("/items/0"));
        // 同一门店的负责人和店长收件信息不同，负责人仍能选择店长的常用地址。
        var ownerChoices = body(200, send("GET", options, null, other, null)).get("items");
        assertThat(ownerChoices.size()).isEqualTo(2);
        assertThat(ownerChoices.get(1).get("addressId").asString()).isEqualTo("39513");
        assertThat(ownerChoices.get(1).get("isDefault").asBoolean()).isFalse();
        jdbc.update("UPDATE customer_club_purchase_role SET status='REVOKED' WHERE id=39511");
        body(404, send("GET", options + "?clubId=39510", null, member, null));
        assertThat(body(200, send("GET", options, null, member, null)).get("items").isEmpty()).isTrue();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void createsOneCashOrderFromASignedQuoteAndRejectsInvalidRetries(CapturedOutput output) throws Exception {
        seed();
        String buyerToken = tokenFor(BUYER);
        String otherToken = tokenFor(OTHER_BUYER);
        var purchase = purchase(2, 2);
        var subjects = body(200, send("GET", "/api/mini/v1/trade/order-club-options", null, buyerToken, null));
        assertThat(subjects.get("items").isEmpty()).isTrue();
        assertThat(subjects.at("/allowedSettlementModes/0").asString()).isEqualTo("CASH");
        var addresses = body(200, send("GET", "/api/mini/v1/trade/order-address-options", null, buyerToken, null));
        assertThat(addresses.get("clubId").isNull()).isTrue();
        assertThat(addresses.get("items").size()).isEqualTo(1);
        assertThat(addresses.at("/items/0/addressId").asString()).isEqualTo(Long.toString(ADDRESS));
        assertThat(addresses.at("/items/0/receiverPhone").asString()).isEqualTo("138****0053");
        body(401, send("POST", ORDERS + "/quote", purchase, null, null));
        var address = body(404, send("POST", ORDERS + "/quote", purchase, otherToken, null));
        assertThat(address.get("code").asString()).isEqualTo("NOT_FOUND");
        assertThat(address.get("detail").asString()).isEqualTo("收货地址不存在或不可用，请重新选择收货地址");
        var invalidAddress = new LinkedHashMap<>(purchase);
        invalidAddress.put("addressId", "9999999999999999999");
        var invalidId = body(400, send("POST", ORDERS + "/quote", invalidAddress, buyerToken, null));
        assertThat(invalidId.at("/errors/0/field").asString()).isEqualTo("addressId");
        assertThat(invalidId.get("detail").asString()).contains("重新选择地址").doesNotContain("9999999999999999999");
        var missingTerm = new LinkedHashMap<>(purchase);
        missingTerm.put("settlementMode", "CREDIT");
        var invalidTerm = body(400, send("POST", ORDERS + "/quote", missingTerm, buyerToken, null));
        assertThat(invalidTerm.get("code").asString()).isEqualTo("INVALID_PARAMETER");
        assertThat(invalidTerm.at("/errors/0/field").asString()).isEqualTo("termCode");
        assertThat(invalidTerm.get("detail").asString()).isEqualTo("账期支付请选择账期档位");
        var fractional = new LinkedHashMap<>(purchase);
        fractional.put("items", List.of(
                Map.of("offerId", CASE_OFFER, "skuCode", "QA-SKU-CASE", "quantity", new BigDecimal("2.5"))));
        body(400, send("POST", ORDERS + "/quote", fractional, buyerToken, null));

        // 选择后修改地址，旧报价不能沿用。删除后不能继续按旧地址询价。
        var temporary = body(201, send("POST", "/api/mini/v1/addresses", Map.of("receiverName", "报价收件人",
                "receiverPhone", "13800000054", "provinceCode", "410000", "cityCode", "410300",
                "districtCode", "410311", "detailAddress", "测试路 1 号"), buyerToken, null));
        var changedAddress = new LinkedHashMap<>(purchase);
        changedAddress.put("addressId", temporary.get("addressId").asString());
        String temporaryPath = "/api/mini/v1/addresses/" + temporary.get("addressId").asString();
        String previous = quoteToken(body(200, send("POST", ORDERS + "/quote", changedAddress, buyerToken, null)));
        body(200, send("PATCH", temporaryPath, Map.of("version", "1", "detailAddress", "测试路 2 号"), buyerToken, null));
        var stale = body(409, send("POST", ORDERS, submission(changedAddress, previous, null), buyerToken, "qa-new-address"));
        assertThat(stale.get("code").asString()).isEqualTo("QUOTE_CHANGED");
        assertThat(send("DELETE", temporaryPath + "?version=2", null, buyerToken, null).statusCode()).isEqualTo(204);
        body(404, send("POST", ORDERS + "/quote", changedAddress, buyerToken, null));

        String removedQuote = quoteToken(body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null)));
        assertThat(tokens.delete("rigour:mall:trade:quote:" + removedQuote.substring(0, 43))).isTrue();
        var expired = body(409, send("POST", ORDERS, submission(purchase, removedQuote, null), buyerToken, "qa-expired"));
        assertThat(expired.get("code").asString()).isEqualTo("QUOTE_CHANGED");
        assertThat(expired.get("detail").asString()).contains("请重新预结算").doesNotContain(removedQuote);
        assertThat(expired.get("traceId").asString()).isNotBlank();

        String beforeWithdrawal = quoteToken(body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null)));
        jdbc.update("UPDATE catalog_category SET published=0, version=version+1 WHERE code='QA-CHECKOUT-PARENT'");
        assertThat(body(409, send("POST", ORDERS + "/quote", purchase, buyerToken, null))
                .get("code").asString()).isEqualTo("STATE_CONFLICT");
        assertThat(body(409, send("POST", ORDERS, submission(purchase, beforeWithdrawal, null),
                buyerToken, "qa-category-withdrawn")).get("code").asString()).isEqualTo("QUOTE_CHANGED");
        assertThat(countOrders()).isZero();
        jdbc.update("UPDATE catalog_category SET published=1, version=version+1 WHERE code='QA-CHECKOUT-PARENT'");
        jdbc.update("UPDATE catalog_category SET published=0, version=version+1 WHERE code='QA-GIFT-CATEGORY'");
        assertThat(body(409, send("POST", ORDERS + "/quote", purchase, buyerToken, null))
                .get("code").asString()).isEqualTo("STATE_CONFLICT");
        jdbc.update("UPDATE catalog_category SET published=1, version=version+1 WHERE code='QA-GIFT-CATEGORY'");

        String staleQuote = quoteToken(body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null)));
        jdbc.update("UPDATE catalog_sku SET base_price=13.75,version=version+1 WHERE sku_code='QA-SKU-CASE'");
        body(409, send("POST", ORDERS, submission(purchase, staleQuote, null), buyerToken, "qa-stale"));

        jdbc.update("UPDATE catalog_sku SET base_price=0.00,version=version+1 WHERE sku_code='QA-SKU-CASE'");
        String products = "/api/mini/v1/catalog/products";
        var listed = body(200, send("GET", products + "?categoryCode=QA-CHECKOUT-CATEGORY", null, null, null));
        var unavailable = listed.get("items").valueStream()
                .filter(item -> CASE_OFFER.equals(item.get("saleProductNo").asString())).findFirst().orElseThrow();
        assertThat(unavailable.get("buyable").asBoolean()).isFalse();
        assertThat(unavailable.at("/defaultOffer/buyable").asBoolean()).isFalse();
        var product = body(200, send("GET", products + "/" + CASE_OFFER, null, null, null));
        assertThat(product.get("buyable").asBoolean()).isFalse();
        assertThat(product.at("/offers/0/buyable").asBoolean()).isFalse();
        assertThat(body(409, send("POST", ORDERS + "/quote", purchase, buyerToken, null))
                .get("code").asString()).isEqualTo("STATE_CONFLICT");
        jdbc.update("UPDATE catalog_sku SET base_price=12.50,version=version+1 WHERE sku_code='QA-SKU-CASE'");
        assertThat(countOrders()).isZero();

        jdbc.update("UPDATE sys_dict_item SET item_label='整件箱' WHERE dict_code='product_aux_unit' AND item_code='箱'");
        // 个人现金单没有基础优惠时，即便洛阳销售授权达到最低金额，也必须按原价预结算。
        var regular = body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null));
        assertMoney(regular, "/payableAmount", "190.00");
        assertMoney(regular, "/discountAmount", "0.00");
        jdbc.update("UPDATE credit_risk_policy SET cash_discount_enabled=1,cash_discount=7.25 WHERE policy_version='ORDER-WARNING'");
        var better = body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null));
        assertMoney(better, "/payableAmount", "137.75");
        jdbc.update("UPDATE credit_risk_policy SET cash_discount=8.75 WHERE policy_version='ORDER-WARNING'");
        body(409, send("POST", ORDERS, submission(purchase, quoteToken(better), null), buyerToken, "qa-changed-base-rate"));
        jdbc.update("UPDATE credit_risk_policy SET cash_discount=8 WHERE policy_version='ORDER-WARNING'");
        var quoted = body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null));
        // 报价后变更销售权限，不影响本次现金报价或并发提交的唯一性。
        jdbc.update("UPDATE catalog_cash_discount_rule SET enabled=0,version=version+1 WHERE id=39662");
        jdbc.update("UPDATE sys_dict_item SET item_label='箱' WHERE dict_code='product_aux_unit' AND item_code='箱'");
        String quoteToken = quoteToken(quoted);
        assertThat(quoted.get("approvalRequired").asBoolean()).isFalse();
        assertThat(quoted.get("settlementMode").asString()).isEqualTo("CASH");
        assertMoney(quoted, "/discountRate", "0.80");
        var noSms = body(400, send("POST", "/api/mini/v1/trade/order-approvals/send",
                Map.of("order", purchase, "quoteToken", quoteToken), buyerToken, null));
        assertThat(noSms.get("detail").asString()).contains("现金下单无需负责人验证");
        assertMoney(quoted, "/goodsAmount", "190.00");
        assertMoney(quoted, "/discountAmount", "38.00");
        assertMoney(quoted, "/freightAmount", "0.00");
        assertMoney(quoted, "/payableAmount", "152.00");
        var caseLine = quoted.get("items").valueStream()
                .filter(item -> CASE_OFFER.equals(item.get("offerId").asString())).findFirst().orElseThrow();
        assertThat(caseLine.get("quantity").asInt()).isEqualTo(2);
        assertThat(caseLine.get("saleUnitName").asString()).isEqualTo("整件箱");
        assertThat(caseLine.get("defaultWarehouseCode").asString()).isEqualTo("QA-WH-HQ");
        assertThat(caseLine.get("packQty").asInt()).isEqualTo(6);
        assertThat(caseLine.get("baseUnitQuantity").asInt()).isEqualTo(12);
        assertMoney(caseLine, "/unitPrice", "75.00");
        assertMoney(caseLine, "/lineDiscountAmount", "30.00");
        assertMoney(caseLine, "/linePayableAmount", "120.00");
        var gift = quoted.get("promotionOptions").valueStream()
                .filter(item -> GIFT_RULE.equals(item.get("selectionId").asString())).findFirst().orElseThrow();
        assertThat(gift.get("eligible").asBoolean()).isTrue();
        assertThat(gift.get("selected").asBoolean()).isTrue();
        assertThat(gift.at("/gift/skuCode").asString()).isEqualTo("QA-SKU-GIFT");

        var payload = submission(purchase, quoteToken, "验收备注");
        body(400, send("POST", ORDERS, payload, buyerToken, null));
        body(409, send("POST", ORDERS, submission(purchase(2, 3), quoteToken, null), buyerToken, "qa-changed-qty"));
        String tampered = quoteToken.substring(0, 44) + (quoteToken.charAt(44) == 'A' ? 'B' : 'A')
                + quoteToken.substring(45);
        body(409, send("POST", ORDERS, submission(purchase, tampered, null), buyerToken, "qa-tampered"));
        assertThat(countOrders()).isZero();

        var request = request("POST", ORDERS, payload, buyerToken, "qa-parallel");
        var first = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        var second = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        var completed = List.of(first.get(), second.get());
        assertThat(completed).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 201);
        var created = body(201, completed.stream().filter(item -> item.statusCode() == 201).findFirst().orElseThrow());
        var replayed = body(200, completed.stream().filter(item -> item.statusCode() == 200).findFirst().orElseThrow());
        assertThat(replayed).isEqualTo(created);
        assertThat(created.get("orderNo").isString()).isTrue();
        String orderNo = created.get("orderNo").asString();
        assertThat(orderNo).matches("DD[1-9][0-9]{0,18}");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM finance_receivable WHERE order_no=? AND club_code IS NULL
                AND receivable_no=CONCAT('AR',id) AND receivable_amount=152.00 AND received_amount=0
                AND status='OPEN' AND due_date IS NULL AND deleted=0
                """, Long.class, orderNo)).isEqualTo(1L);
        assertThat(created.get("displayStatus").isNull()).isTrue();
        assertThat(created.get("paymentStatus").asString()).isEqualTo("UNPAID");
        assertThat(created.get("nextAction").asString()).isEqualTo("PAY");
        assertMoney(created, "/payableAmount", "152.00");
        assertThat(created.get("paymentDeadlineAt").isString()).isTrue();

        // 修改基础折扣后，仅重新预结算的报价变化。已存订单、应收和原始成交版本保持一致。
        jdbc.update("UPDATE credit_risk_policy SET cash_discount=7.5 WHERE policy_version='ORDER-WARNING'");
        var fresh = body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null));
        assertMoney(fresh, "/payableAmount", "142.50");
        var placed = body(200, send("GET", ORDERS + "/" + orderNo, null, buyerToken, null));
        assertMoney(placed, "/order/payableAmount", "152.00");
        // 当前报价已变，登记新支付尝试仍使用原单金额，不能用新报价替换成交价。
        var payable = checkPayment(BUYER, orderNo, 1);
        assertThat(payable.amountFen()).isEqualTo(15200);
        assertThat(payable.paymentDeadlineAt().toString()).isEqualTo(created.get("paymentDeadlineAt").asString());
        assertThat(checkPayment(BUYER, orderNo, 1)).isEqualTo(payable);
        assertThatThrownBy(() -> checkPayment(OTHER_BUYER, orderNo, 1)).isInstanceOf(BizException.class)
                .hasMessageContaining("订单不存在或不可见");
        assertThatThrownBy(() -> checkPayment(BUYER, orderNo, 2)).isInstanceOf(BizException.class)
                .hasMessageContaining("订单报价");
        assertThatThrownBy(() -> payments.lockPayable(BUYER, orderNo, 1))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        assertThat(placed.at("/order/pricingVersion").asInt()).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order o
                JOIN trade_order_price_version p ON p.order_no=o.order_no AND p.version_no=o.current_price_version_no
                JOIN finance_receivable r ON r.order_no=o.order_no
                WHERE o.order_no=? AND p.version_no=1 AND p.adjusted_amount=152 AND o.payable_amount=152
                  AND r.receivable_amount=152 AND r.received_amount=0
                """, Long.class, orderNo)).isOne();
        jdbc.update("UPDATE credit_risk_policy SET cash_discount=8 WHERE policy_version='ORDER-WARNING'");

        String redisKey = "rigour:mall:trade:quote:" + quoteToken.substring(0, 43);
        tokens.delete(redisKey);
        assertThat(tokens.hasKey(redisKey)).isFalse();
        assertThat(body(200, send("POST", ORDERS, payload, buyerToken, "qa-parallel"))).isEqualTo(created);
        body(409, send("POST", ORDERS, payload, buyerToken, "qa-different-key"));
        body(409, send("POST", ORDERS, submission(purchase, quoteToken, "修改备注"), buyerToken, "qa-parallel"));
        assertThat(countOrders()).isEqualTo(1);
        long orderId = jdbc.queryForObject("SELECT id FROM trade_order WHERE order_no=?", Long.class, orderNo);
        assertThat(orderNo).isEqualTo("DD" + orderId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order_item WHERE order_no=?", Long.class, orderNo))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT ordered_qty FROM trade_order_item WHERE order_no=? AND sku_code='QA-SKU-CASE'",
                Integer.class, orderNo)).isEqualTo(12);
        assertThat(jdbc.queryForObject("SELECT planned_qty FROM trade_order_gift WHERE order_no=? AND sku_code='QA-SKU-GIFT'",
                Integer.class, orderNo)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT detail_address FROM trade_order_address_snapshot WHERE order_no=?",
                String.class, orderNo)).isEqualTo("结算验收测试地址");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_payment_txn WHERE order_no=?", Long.class, orderNo))
                .isZero();
        // 未支付时已经按商品和赠品分仓，但不能提前产生真实出库任务。
        assertThat(jdbc.queryForList("""
                SELECT default_warehouse_code FROM trade_order_item WHERE order_no=? ORDER BY sku_code
                """, String.class, orderNo)).containsExactly("QA-WH-HQ", "QA-WH-LY");
        assertThat(jdbc.queryForObject("SELECT default_warehouse_code FROM trade_order_gift WHERE order_no=?",
                String.class, orderNo)).isEqualTo("QA-WH-LY");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM supply_fulfillment_task WHERE order_no=?",
                Long.class, orderNo)).isZero();

        // 调整后续订单的直发品类，首次下单的仓库不能按新规则重新推断。
        jdbc.update("""
                UPDATE supply_fulfillment_policy
                SET hq_only_categories_json=JSON_ARRAY('QA-CHECKOUT-CATEGORY','QA-GIFT-CATEGORY'), version=version+1
                WHERE policy_version='QA-CHECKOUT-ROUTE'
                """);
        assertThat(body(200, send("POST", ORDERS, payload, buyerToken, "qa-parallel"))).isEqualTo(created);
        var login = body(200, send("POST", "/api/admin/v1/auth/login",
                Map.of("username", "qa-checkout-admin", "password", CASH_PASSWORD), null, null));
        String adminToken = login.get("accessToken").asString();
        var adminList = body(200, send("GET", ADMIN_ORDERS + "?keyword=" + orderNo, null, adminToken, null));
        assertThat(adminList.get("total").asLong()).isEqualTo(1);
        assertThat(adminList.at("/items/0/orderNo").asString()).isEqualTo(orderNo);
        assertThat(adminList.at("/items/0/warehouseNames").valueStream().map(JsonNode::asString).toList())
                .containsExactlyInAnyOrder("结算验收总部仓", "结算验收洛阳仓");
        var detail = body(200, send("GET", ADMIN_ORDERS + "/" + orderNo, null, adminToken, null));
        assertThat(detail.at("/order/orderNo").asString()).isEqualTo(orderNo);
        assertThat(detail.at("/order/sourceName").asString()).isEqualTo("瑞盖体育商城小程序");
        assertThat(detail.at("/logistics/warehouseNames").valueStream().map(JsonNode::asString).toList())
                .containsExactlyInAnyOrder("结算验收总部仓", "结算验收洛阳仓");
        assertThat(detail.get("items").valueStream()
                .map(item -> item.get("skuCode").asString() + ":" + item.at("/warehouseNames/0").asString()).toList())
                .containsExactlyInAnyOrder("QA-SKU-CASE:结算验收总部仓", "QA-SKU-PIECE:结算验收洛阳仓", "QA-SKU-GIFT:结算验收洛阳仓");
        assertMoney(detail, "/amounts/freightAmount", "0.00");
        assertThat(detail.get("items").valueStream()
                .filter(item -> "QA-SKU-CASE".equals(item.get("skuCode").asString()))
                .map(item -> new BigDecimal(item.get("discountAmount").asString())).findFirst().orElseThrow())
                .isEqualByComparingTo("30.00");
        assertThat(detail.at("/buyerAndShipping/shippingAddress").asString()).contains("结算验收测试地址");
        assertThat(detail.get("items").valueStream().map(item -> item.get("itemKind").asString()).toList())
                .containsExactlyInAnyOrder("SALE", "SALE", "GIFT");

        verifyCartConflictRollsBack(buyerToken, adminToken);
        var releaseLogs = output.getAll().lines().filter(line -> line.contains("releaseOrder ")).toList();
        assertThat(releaseLogs).anyMatch(line -> line.contains("结果=提交") && line.contains("release-DD"))
                .anyMatch(line -> line.contains("结果=回滚") && line.contains("release-DD"));
        assertThat(String.join("\n", releaseLogs)).doesNotContain(buyerToken, adminToken, "结算验收测试地址");
        var fulfillmentLogs = output.getAll().lines()
                .filter(line -> line.contains("createFulfillment ") || line.contains("getFulfillmentProgress "))
                .toList();
        assertThat(fulfillmentLogs).anyMatch(line -> line.contains("createFulfillment ") && line.contains("请求键=release-"))
                .anyMatch(line -> line.contains("createFulfillment ") && line.contains("阶段=READY_TO_SHIP") && line.contains("耗时毫秒="))
                .anyMatch(line -> line.contains("createFulfillment ") && line.contains("结果=提交"))
                .anyMatch(line -> line.contains("createFulfillment ") && line.contains("结果=回滚"))
                .anyMatch(line -> line.contains("createFulfillment ") && line.contains("来源行=GIFT/")
                        && line.contains("任务=TASK-QA-WH-HQ 仓=QA-WH-HQ"))
                .anyMatch(line -> line.contains("getFulfillmentProgress ") && line.contains("订单号=" + orderNo) && line.contains("traceId="));
        assertThat(String.join("\n", fulfillmentLogs))
                .doesNotContain(buyerToken, adminToken, "结算验收测试地址", "WX-QA-MULTI");
        String path = ORDERS + "/" + orderNo;
        assertThat(body(200, send("GET", ORDERS + "?keyword=" + orderNo, null, buyerToken, null))
                .at("/items/0/paymentStatus").asString()).isEqualTo("UNPAID");
        assertThat(body(200, send("GET", ORDERS + "?managed=true", null, buyerToken, null))
                .get("total").asLong()).isZero();
        var mine = body(200, send("GET", path, null, buyerToken, null));
        assertThat(mine.at("/order/closed").asBoolean()).isFalse();
        assertThat(mine.get("buyerNote").asString()).isEqualTo("验收备注");
        assertMoney(mine, "/discountRate", "0.80");
        assertThat(mine.at("/order/closedAt").isNull()).isTrue();
        assertThat(mine.at("/order/closeReason").isNull()).isTrue();
        assertThat(mine.get("canCancel").asBoolean()).isTrue();
        assertThat(mine.at("/order/termCode").isNull()).isTrue();
        assertThat(mine.at("/order/creditDays").isNull()).isTrue();
        assertThat(mine.at("/order/creditReleased").isNull()).isTrue();
        assertThat(mine.at("/order/outstandingAmount").isNull()).isTrue();
        assertThat(mine.at("/order/settledAt").isNull()).isTrue();
        assertThat(mine.get("items").size()).isEqualTo(3);
        assertThat(mine.at("/order/previewItems").valueStream().map(i -> i.get("skuCode").asString()).toList())
                .containsExactlyInAnyOrder("QA-SKU-CASE", "QA-SKU-PIECE");
        assertThat(mine.at("/address/receiverPhone").asString()).contains("****");
        assertThat(body(200, send("GET", path + "/logistics", null, buyerToken, null)).isEmpty()).isTrue();
        body(404, send("GET", path, null, otherToken, null));
        body(404, send("GET", path + "/logistics", null, otherToken, null));
        long version = mine.at("/order/version").asLong();
        body(409, send("POST", path + "/reminders?version=" + version, null, buyerToken, "qa-remind"));
        String cancel = path + "/cancel?version=" + version;
        body(404, send("POST", cancel, null, otherToken, "qa-others"));
        body(404, send("POST", cancel.replace("/DD", "/dd"), null, buyerToken, "qa-wrong-case"));
        // 历史异常情形：只有商品行留下出库事实时也要拦截，不能依赖主单状态。
        jdbc.update("UPDATE trade_order_item SET shipped_qty=1 WHERE order_no=?", orderNo);
        assertThat(body(200, send("GET", path, null, buyerToken, null)).get("canCancel").asBoolean()).isFalse();
        body(409, send("POST", cancel, null, buyerToken, "qa-shipped-line"));
        jdbc.update("UPDATE trade_order_item SET shipped_qty=0 WHERE order_no=?", orderNo);
        body(409, send("POST", path + "/cancel?version=" + (version + 1), null, buyerToken, "qa-old"));
        for (int i = 0; i < 2; i++) {
            assertThat(send("POST", cancel, null, buyerToken, "qa-cancel").statusCode()).isEqualTo(204);
        }
        assertThat(body(200, send("GET", path, null, buyerToken, null))
                .at("/order/paymentStatus").asString()).isEqualTo("CANCELED");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM finance_receivable WHERE order_no=? AND deleted=1 AND status='CLOSED'
                """, Long.class, orderNo)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_status_log WHERE order_no=? AND to_status='CANCELLED'
                """, Long.class, orderNo)).isEqualTo(1);
        assertThatThrownBy(() -> checkPayment(BUYER, orderNo, 1)).isInstanceOf(BizException.class)
                .hasMessageContaining("待支付");
        verifyClosedPayment(orderNo, buyerToken, adminToken, "CANCELLED", 39898L);
        verifyExpiry(buyerToken, adminToken, purchase);
        verifyWarehouseFallbacks(buyerToken, purchase);
    }

    private CashPaymentPreparation.Payable checkPayment(long buyer, String orderNo, int pricingVersion) {
        var attempt = new TransactionTemplate(tx.getTransactionManager());
        attempt.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
        return attempt.execute(status -> payments.lockPayable(buyer, orderNo, pricingVersion));
    }

    private void verifyExpiry(String buyer, String admin, Map<String, Object> purchase) throws Exception {
        var quote = body(200, send("POST", ORDERS + "/quote", purchase, buyer, null));
        var created = body(201, send("POST", ORDERS, submission(purchase, quoteToken(quote), null), buyer, "qa-expiry"));
        String no = created.get("orderNo").asString();
        expiry.scan();
        verify(paymentChannel, never()).confirmClosedUnpaid(any());
        jdbc.update("""
                UPDATE trade_order SET created_at=UTC_TIMESTAMP(6)-INTERVAL 1 HOUR,
                    pay_expire_at=UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE WHERE order_no=?
                """, no);
        assertThatThrownBy(() -> checkPayment(BUYER, no, 1)).isInstanceOf(BizException.class)
                .hasMessageContaining("付款期限");
        // 单独篡改付款截止时间不能触发关单，必须符合首次提交的冻结记录。
        expiry.scan();
        verify(paymentChannel, never()).confirmClosedUnpaid(any());
        jdbc.update("""
                UPDATE trade_order_submission s JOIN trade_order o ON o.order_no=s.order_no
                SET s.original_deadline=o.pay_expire_at WHERE s.order_no=?
                """, no);
        // 无回执、查单失败、查单期间并发改版，均不得关闭订单或应收。
        when(paymentChannel.confirmClosedUnpaid(any())).thenReturn(null)
                .thenThrow(new IllegalStateException("模拟查单超时"))
                .thenAnswer(invocation -> {
                    jdbc.update("UPDATE trade_order SET version=version+1 WHERE order_no=?", no);
                    return new CashOrderExpiry.Confirmation(invocation.getArgument(0), "QA-STALE");
                }).thenAnswer(invocation -> new CashOrderExpiry.Confirmation(invocation.getArgument(0), "QA-CLOSED"));
        for (int i = 0; i < 3; i++) {
            expiry.scan();
            assertState(no, "PENDING_PAY");
        }
        // 历史单出现出库事实时，即使渠道确认也不能超时关闭。
        jdbc.update("UPDATE trade_order_item SET shipped_qty=1 WHERE order_no=?", no);
        expiry.scan();
        assertState(no, "PENDING_PAY");
        jdbc.update("UPDATE trade_order_item SET shipped_qty=0 WHERE order_no=?", no);
        jdbc.execute("""
                ALTER TABLE trade_order_status_log ADD CONSTRAINT ck_qa_timeout
                CHECK (to_status <> 'CLOSED' OR from_status <> 'PENDING_PAY')
                """);
        try {
            expiry.scan();
            assertState(no, "PENDING_PAY");
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM finance_receivable WHERE order_no=? AND status='OPEN' AND deleted=0
                    """, Long.class, no)).isOne();
        } finally {
            jdbc.execute("ALTER TABLE trade_order_status_log DROP CHECK ck_qa_timeout");
        }
        expiry.scan();
        expiry.scan();
        assertState(no, "CLOSED");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_status_log WHERE order_no=? AND from_status='PENDING_PAY'
                AND to_status='CLOSED' AND operator_type='SYSTEM'
                """, Long.class, no)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_admin_request WHERE request_key=? AND action_code='CASH_TIMEOUT'
                  AND result_json->>'$.source'='CHANNEL_CLOSED' AND result_json->>'$.reference'='QA-CLOSED'
                """, Long.class, no)).isOne();
        verifyClosedPayment(no, buyer, admin, "CLOSED", 39899L);
    }

    /** 已取消与超时关闭都可能遇到实扣。两个端口的列表、详情和放行事务必须保持同一结论。 */
    private void verifyClosedPayment(String no, String buyer, String admin, String state, long id) throws Exception {
        String transaction = "WX-LATE-" + id;
        assertThatThrownBy(() -> releases.releaseCash(no, transaction)).isInstanceOf(BizException.class);
        jdbc.update("""
                INSERT INTO finance_payment_txn
                    (id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                SELECT ?,?,order_no,'WECHAT',?,payable_amount,'SUCCEEDED',
                       UTC_TIMESTAMP(6),current_price_version_no FROM trade_order WHERE order_no=?
                """, id, "ZF" + id, transaction, no);
        assertThat(releases.releaseCash(no, transaction)).isFalse();
        assertThat(releases.releaseCash(no, transaction)).isFalse();
        assertThatThrownBy(() -> releases.releaseCash(no, "WX-OTHER")).isInstanceOf(BizException.class);
        assertState(no, state);
        var order = body(200, send("GET", ORDERS + "/" + no, null, buyer, null)).get("order");
        var row = body(200, send("GET", ORDERS + "?keyword=" + no, null, buyer, null)).at("/items/0");
        for (var item : List.of(order, row)) {
            assertThat(item.get("paymentStatus").asString()).isEqualTo("CANCELED");
            assertThat(item.get("closed").asBoolean()).isTrue();
            assertThat(item.get("closedAt").isString()).isTrue();
            assertThat(item.get("closeReason").asString()).isEqualTo(state.equals("CLOSED") ? "支付超时" : "订单已取消");
        }
        assertThat(row.get("closedAt")).isEqualTo(order.get("closedAt"));
        assertThat(body(200, send("GET", ADMIN_ORDERS + "/" + no, null, admin, null))
                .at("/payment/paymentStatus").asString()).isEqualTo("CANCELED");
        assertThat(body(200, send("GET", ADMIN_ORDERS + "?keyword=" + no + "&paymentStatus=PAID", null, admin, null))
                .path("total").asLong()).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_admin_request WHERE action_code='REVIEW_CLOSED_PAYMENT'
                AND request_key=? AND JSON_UNQUOTE(result_json)=?
                """, Long.class, "ZF" + id, no)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order o JOIN finance_receivable r ON r.order_no=o.order_no
                WHERE o.order_no=? AND o.paid_at IS NULL AND r.status='CLOSED' AND r.deleted=1
                """, Long.class, no)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt WHERE bank_serial_no=?", Long.class, transaction)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_admin_request WHERE request_key=?
                  AND action_code IN ('RELEASE_ORDER','CREATE_FULFILLMENT')
                """, Long.class, no)).isZero();
        assertThat(dispatcher.dispatch(no)).isFalse();
    }

    private void verifyWarehouseFallbacks(String buyerToken, Map<String, Object> purchase) throws Exception {
        // 策略服务异常时不能误派同城仓；候选仓也不可用时，暂缺仓码，实购与赠品一起等待补推。
        doThrow(new IllegalStateException("模拟仓储策略不可用")).doReturn("{")
                .when(routing).headquartersCategories(any(), anyBoolean());
        var fallback = body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null));
        assertThat(fallback.get("items").valueStream().map(i -> i.get("defaultWarehouseCode").asString()).toList())
                .containsExactly("QA-WH-HQ", "QA-WH-HQ");
        doThrow(new IllegalStateException("模拟仓储查询失败")).when(routing).dispatchCandidates(anyString(), anyBoolean());
        var deferred = body(201, send("POST", ORDERS, submission(purchase, quoteToken(fallback), null),
                buyerToken, "qa-route-unavailable"));
        assertMoney(deferred, "/payableAmount", "152.00");
        assertThat(deferred.get("defaultWarehouseCodes").isEmpty()).isTrue();
        String no = deferred.get("orderNo").asString();
        for (String table : List.of("trade_order_item", "trade_order_gift")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table +
                    " WHERE order_no=? AND default_warehouse_code IS NULL", Long.class, no))
                    .isEqualTo(table.endsWith("item") ? 2L : 1L);
        }
        org.mockito.Mockito.reset(routing);

        // 报价后同城新增第二座仓，提交按最新候选改派总部，商品、价格和赠品未变，无须重新确认。
        var before = body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null));
        assertThat(before.get("items").valueStream().map(i -> i.get("defaultWarehouseCode").asString()).toList())
                .containsExactlyInAnyOrder("QA-WH-HQ", "QA-WH-LY");
        jdbc.update("UPDATE supply_warehouse SET status='ENABLED' WHERE warehouse_code='QA-WH-LY-SECOND'");
        var quote = body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null));
        assertThat(quote.get("items").valueStream().map(i -> i.get("defaultWarehouseCode").asString()).toList())
                .containsExactly("QA-WH-HQ", "QA-WH-HQ");
        for (var ticket : List.of(before, quote)) {
            var created = body(201, send("POST", ORDERS, submission(purchase, quoteToken(ticket), null),
                    buyerToken, ticket == before ? "qa-route-refresh" : "qa-route-multi"));
            assertThat(created.get("defaultWarehouseCodes").valueStream().map(JsonNode::asString).toList())
                    .containsExactly("QA-WH-HQ");
            assertMoney(created, "/payableAmount", "152.00");
        }
        // 无同城仓且总部仓有多家时，按仓储接口的稳定顺序选首个总部仓。
        jdbc.update("UPDATE supply_warehouse SET status='DISABLED' WHERE warehouse_code='QA-WH-LY'");
        jdbc.update("UPDATE supply_warehouse SET warehouse_type='HQ' WHERE warehouse_code='QA-WH-LY-SECOND'");
        var multipleHq = body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null));
        assertThat(multipleHq.get("items").valueStream().map(i -> i.get("defaultWarehouseCode").asString()).toList())
                .containsExactly("QA-WH-HQ", "QA-WH-HQ");
    }

    @Test
    void exposesThePublishedCheckoutOperationsAndResponses() throws Exception {
        var api = body(200, send("GET", "/v3/api-docs", null, null, null));
        var quote = api.get("paths").get(ORDERS + "/quote").get("post");
        var create = api.get("paths").get(ORDERS).get("post");
        var schemas = api.at("/components/schemas");
        var paths = api.get("paths");
        for (String name : List.of("CartChanges", "QuoteOrderRequest", "SubmitOrderRequest")) {
            var lines = schemas.at("/" + name + "/properties/items");
            assertThat(lines.get("minItems").asInt()).isEqualTo(1);
            assertThat(lines.get("maxItems").asInt()).isEqualTo(100);
        }
        for (String name : List.of("SubmitOrderRequest", "SendOrderApproval", "VerifyOrderApproval")) {
            assertThat(schemas.at("/" + name + "/properties/quoteToken/minLength").asInt()).isEqualTo(1);
        }
        assertThat(schemas.at("/QuoteOrderRequest/properties/promotionSelectionIds/items/minLength").asInt())
                .isEqualTo(1);
        assertThat(schemas.at("/CartEdit/anyOf").valueStream().map(r -> r.at("/required/0").asString()))
                .containsExactlyInAnyOrder("quantity", "selected");
        assertThat(schemas.at("/MiniOrderDetail/properties").propertyNames()).contains("buyerNote", "discountRate");
        var fulfillment = schemas.at("/MiniOrderSummary/properties/orderStatus");
        assertThat(fulfillment.get("type").valueStream().map(n -> n.asString()))
                .containsExactlyInAnyOrder("string", "null");
        assertThat(fulfillment.get("enum").valueStream().anyMatch(n -> n.isNull())).isTrue();
        for (String name : List.of("orderStatus", "displayStatus")) {
            var initial = schemas.at("/SubmittedOrder/properties/" + name);
            assertThat(initial.get("type").valueStream().map(n -> n.asString())).contains("null");
            assertThat(initial.get("enum").valueStream().anyMatch(n -> n.isNull())).isTrue();
        }
        assertThat(schemas.at("/MiniOrderSummary/properties/payableAmount/type").asString()).isEqualTo("number");
        assertThat(schemas.at("/MiniOrderDetail/properties/discountRate/type").valueStream().map(n -> n.asString()))
                .containsExactlyInAnyOrder("number", "null");
        assertThat(schemas.at("/RefundRequest/properties/fileIds/items/type").asString()).isEqualTo("string");
        assertThat(schemas.at("/InvoiceApplication/required").valueStream().map(n -> n.asString()))
                .contains("orderNos", "title", "invoiceType");
        assertThat(schemas.at("/InvoiceApplication/properties/orderNos/maxItems").asInt()).isEqualTo(1);
        var keyPattern = create.get("parameters").valueStream()
                .filter(row -> "Idempotency-Key".equals(row.get("name").asString())).findFirst().orElseThrow()
                .at("/schema/pattern").asString();
        assertThat("submit-1").matches(keyPattern);
        assertThat("submit,1").doesNotMatch(keyPattern);
        var cartAdd = paths.get("/api/mini/v1/trade/cart/items").get("post");
        assertThat(cartAdd.get("parameters").valueStream()
                .filter(p -> "Idempotency-Key".equals(p.get("name").asString())).findFirst().orElseThrow()
                .at("/schema/pattern").asString()).isEqualTo(keyPattern);
        var productParams = paths.get("/api/mini/v1/catalog/products").at("/get/parameters");
        var keyword = productParams.valueStream().filter(p -> "keyword".equals(p.get("name").asString()))
                .findFirst().orElseThrow().get("schema");
        assertThat(keyword.has("pattern")).isFalse();
        assertThat(keyword.get("maxLength").asInt()).isEqualTo(100);
        var success = "/responses/200/content/application~1json/schema/$ref";
        assertThat(paths.get(ORDERS + "/submission-result").get("get").at(success).asString()).endsWith("/SubmittedOrder");
        var approvals = "/api/mini/v1/trade/order-approvals/";
        assertThat(paths.get(approvals + "send").get("post").at(success).asString()).endsWith("/OrderApprovalChallenge");
        assertThat(paths.get(approvals + "verify").get("post").at(success).asString()).endsWith("/OrderApprovalGrant");
        assertThat(schemas.at("/MiniOrderShipment/properties").propertyNames()).containsExactlyInAnyOrder(
                "shipmentNo", "warehouseName", "deliveryMode", "carrierName", "trackingNo", "status", "shippedAt", "acceptedAt",
                "canAccept", "lines");
        assertThat(schemas.at("/MiniOrderShipment/properties/lines/items/$ref").asString())
                .endsWith("/MiniOrderShipmentLine");
        var acceptance = paths.get(ORDERS + "/{orderNo}/shipments/{shipmentNo}/acceptance").get("post");
        assertThat(acceptance.get("operationId").asString()).isEqualTo("acceptMiniOrderShipment");
        assertThat(acceptance.at("/security/0/miniBearer").isArray()).isTrue();
        assertThat(acceptance.get("responses").propertyNames()).contains("204", "400", "401", "404", "409");
        assertThat(schemas.at("/MiniOrderDetail/properties/logistics/items/$ref").asString())
                .isEqualTo("#/components/schemas/MiniOrderShipment");
        assertThat(api.get("paths").get(ORDERS + "/{orderNo}/logistics").at("/get/responses/200").toString())
                .contains("#/components/schemas/MiniOrderShipment");
        assertThat(schemas.at("/OrderQuote/properties").has("contractPreview")).isTrue();
        var contractPage = paths.get("/api/mini/v1/trade/order-contracts").get("get");
        assertThat(contractPage.get("operationId").asString()).isEqualTo("orderShopContracts");
        assertThat(contractPage.at("/security/0/miniBearer").isArray()).isTrue();
        assertThat(contractPage.at(success).asString()).endsWith("/MiniContractPage");
        assertThat(contractPage.get("parameters").valueStream().map(p -> p.get("name").asString()))
                .containsExactlyInAnyOrder("status", "page", "size");
        assertThat(schemas.at("/MiniContractPage/properties/items/items/$ref").asString()).endsWith("/MiniContractItem");
        assertThat(schemas.at("/MiniContractPage/properties/counts/$ref").asString()).endsWith("/MiniContractCounts");
        assertThat(schemas.at("/MiniContractCounts/properties").propertyNames()).containsExactlyInAnyOrder(
                "all", "active", "pendingSign", "settled", "expired", "review");
        assertThat(schemas.at("/MiniOrderSummary/properties").propertyNames())
                .contains("pricingVersion", "discountSource", "remindDays", "remindDate", "reminderDue");
        assertThat(schemas.at("/MiniCreditOptions/properties").has("cashEnabled")).isTrue();
        assertThat(schemas.at("/MiniCreditOptions/properties").has("signingReady")).isTrue();
        assertThat(schemas.at("/CreditContractPreview/properties").has("agreementDigest")).isTrue();
        assertThat(schemas.at("/SubmitOrderRequest/properties").has("creditSignature")).isTrue();
        assertThat(api.get("paths").get(ORDERS + "/submission-result").at("/get/operationId").asString())
                .isEqualTo("orderShopSubmissionResult");
        assertThat(quote.get("operationId").asString()).isEqualTo("orderShopQuote");
        assertThat(create.get("operationId").asString()).isEqualTo("orderShopCreate");
        var clubs = api.get("paths").get("/api/mini/v1/trade/order-club-options").get("get");
        assertThat(clubs.get("operationId").asString()).isEqualTo("orderShopClubOptions");
        assertThat(clubs.at("/security/0/miniBearer").isArray()).isTrue();
        var addresses = api.get("paths").get("/api/mini/v1/trade/order-address-options").get("get");
        assertThat(addresses.get("operationId").asString()).isEqualTo("orderShopAddressOptions");
        assertThat(addresses.at("/security/0/miniBearer").isArray()).isTrue();
        assertThat(quote.at("/responses/200/content/application~1json/schema/$ref").asString())
                .isEqualTo("#/components/schemas/OrderQuote");
        assertThat(create.at("/responses/201/content/application~1json/schema/$ref").asString())
                .isEqualTo("#/components/schemas/SubmittedOrder");
        assertThat(create.at("/responses/200").isMissingNode()).isFalse();
        assertThat(create.at("/responses/409").isMissingNode()).isFalse();
        assertThat(create.get("parameters").valueStream()
                .filter(parameter -> "Idempotency-Key".equals(parameter.get("name").asString())).toList())
                .singleElement().satisfies(parameter -> assertThat(parameter.get("required").asBoolean()).isTrue());
    }

    private void verifyCartConflictRollsBack(String buyerToken, String adminToken) throws Exception {
        jdbc.update("""
                INSERT INTO trade_cart_item (id,user_no,club_code,sale_product_no,sku_code,quantity)
                VALUES (39681,'QA-CHECKOUT-BUYER','',?,'QA-SKU-CASE',15),
                       (39683,'QA-CHECKOUT-OTHER','',?,'QA-SKU-PIECE',20),
                       (39684,'QA-CHECKOUT-BUYER','QA-CHECKOUT-CLUB',?,'QA-SKU-PIECE',20)
                """, CASE_OFFER, PIECE_OFFER, PIECE_OFFER);
        var purchase = new LinkedHashMap<>(purchase(2, 3));
        purchase.put("source", "CART");
        assertCartConflict(body(409, send("POST", ORDERS + "/quote", purchase, buyerToken, null)));

        jdbc.update("""
                INSERT INTO trade_cart_item (id,user_no,club_code,sale_product_no,sku_code,quantity,selected)
                VALUES (39682,'QA-CHECKOUT-BUYER','',?,'QA-SKU-PIECE',3,0)
                """, PIECE_OFFER);
        assertCartConflict(body(409, send("POST", ORDERS + "/quote", purchase, buyerToken, null)));
        var cartItems = "/api/mini/v1/trade/cart/items";
        body(200, send("PATCH", cartItems, Map.of("items", List.of(
                Map.of("itemId", "39682", "version", "1", "selected", true))), buyerToken, null));
        // 旧购物车中 15 件虽够买 2 箱，但整行不符合当前每箱 6 件的箱规。
        assertCartConflict(body(409, send("POST", ORDERS + "/quote", purchase, buyerToken, null)));
        body(200, send("PATCH", cartItems, Map.of("items", List.of(
                Map.of("itemId", "39681", "version", "1", "quantity", 3))), buyerToken, null));
        // 总部暂停时允许直发商品及赠品暂缺仓，普通商品仍按唯一城市仓结算。
        jdbc.update("UPDATE supply_warehouse SET status='DISABLED' WHERE warehouse_code='QA-WH-HQ'");
        var quote = body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null));
        var submit = submission(purchase, quoteToken(quote), "验证写入回滚");
        body(200, send("PATCH", cartItems, Map.of("items", List.of(
                Map.of("itemId", "39682", "version", "2", "quantity", 1))), buyerToken, null));
        assertCartConflict(body(409, send("POST", ORDERS, submit, buyerToken, "qa-rolled-back")));
        assertThat(countOrders()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order o
                JOIN trade_order_submission r ON r.order_no=o.order_no
                JOIN trade_order_address_snapshot a ON a.order_no=o.order_no
                JOIN trade_order_price_version p ON p.order_no=o.order_no AND p.version_no=o.current_price_version_no
                JOIN trade_order_gift g ON g.order_no=o.order_no
                JOIN trade_order_status_log l ON l.order_no=o.order_no
                JOIN trade_order_item i ON i.order_no=o.order_no
                WHERE o.user_no='QA-CHECKOUT-BUYER' AND o.club_code IS NULL AND p.version_no=1
                """, Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order_submission", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order_address_snapshot", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order_item", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order_gift", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order_price_version", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order_status_log", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE id=39681", Integer.class)).isEqualTo(18);
        assertThat(jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE id=39682", Integer.class)).isEqualTo(1);

        body(200, send("PATCH", cartItems, Map.of("items", List.of(
                Map.of("itemId", "39682", "version", "3", "quantity", 3, "selected", false))), buyerToken, null));
        assertCartConflict(body(409, send("POST", ORDERS, submit, buyerToken, "qa-rolled-back")));
        assertThat(countOrders()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE id=39681", Integer.class)).isEqualTo(18);
        assertThat(jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE id=39682", Integer.class)).isEqualTo(3);

        body(200, send("PATCH", cartItems, Map.of("items", List.of(
                Map.of("itemId", "39682", "version", "4", "selected", true))), buyerToken, null));
        assertCartConflict(body(409, send("POST", ORDERS, submit, buyerToken, "qa-rolled-back")));
        var refreshed = body(200, send("POST", ORDERS + "/quote", purchase, buyerToken, null));
        submit = submission(purchase, quoteToken(refreshed), "验证写入回滚");
        var created = body(201, send("POST", ORDERS, submit, buyerToken, "qa-rolled-back"));
        assertThat(body(200, send("POST", ORDERS, submit, buyerToken, "qa-rolled-back"))).isEqualTo(created);
        assertThat(countOrders()).isEqualTo(2);
        String orderNo = created.get("orderNo").asString();
        assertThat(jdbc.queryForList("""
                SELECT default_warehouse_code FROM trade_order_item WHERE order_no=? ORDER BY sku_code
                """, String.class, orderNo)).containsExactly(null, "QA-WH-LY");
        assertThat(jdbc.queryForObject("SELECT default_warehouse_code FROM trade_order_gift WHERE order_no=?",
                String.class, orderNo)).isNull();
        assertThat(jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE id=39681", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_cart_item WHERE id=39682", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE id=39683", Integer.class)).isEqualTo(20);
        assertThat(jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE id=39684", Integer.class)).isEqualTo(20);
        verifyMixedFulfillment(orderNo, buyerToken, adminToken);
    }

    /** 真实下单、到账核销、两仓分批发货和开票。只有支付渠道回执和外部仓库实现由测试侧提供。 */
    private void verifyMixedFulfillment(String orderNo, String buyerToken, String adminToken) throws Exception {
        // 两笔模拟回执均按下单时刻到账，避免容器时钟短暂回拨造成未来到账的假象。
        String txn = "WX-QA-MULTI";
        assertThatThrownBy(() -> releases.releaseCash(orderNo, txn)).isInstanceOf(BizException.class);
        jdbc.update("""
                INSERT INTO finance_payment_txn
                    (id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                SELECT 39892,'ZF39892',order_no,'WECHAT',?,payable_amount-0.01,'SUCCEEDED',
                       created_at,current_price_version_no FROM trade_order WHERE order_no=?
                """, txn, orderNo);
        assertThatThrownBy(() -> releases.releaseCash(orderNo, txn)).isInstanceOf(BizException.class);
        jdbc.update("UPDATE finance_payment_txn SET amount=amount+0.01 WHERE id=39892");
        assertThatThrownBy(() -> releases.releaseCash(orderNo, "WX-OTHER")).isInstanceOf(BizException.class);
        // 另有一笔待核渠道交易时不允许仅依赖成功流水放行。
        jdbc.update("""
                INSERT INTO finance_payment_txn
                    (id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                SELECT 39894,'ZF39894',order_no,'WECHAT','WX-CHECK-AGAIN',payable_amount,'RECONCILE_NEEDED',
                       created_at,current_price_version_no FROM trade_order WHERE order_no=?
                """, orderNo);
        assertThatThrownBy(() -> releases.releaseCash(orderNo, txn)).isInstanceOf(BizException.class);
        jdbc.update("UPDATE finance_payment_txn SET status='CLOSED' WHERE id=39894");
        assertState(orderNo, "PENDING_PAY");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt WHERE bank_serial_no=?", Long.class, txn)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_admin_request
                WHERE actor_id=0 AND action_code='CREATE_FULFILLMENT' AND request_key=?
                """, Long.class, orderNo)).isZero();
        assertThat(dispatcher.dispatch(orderNo)).isFalse();
        assertThat(releases.releaseCash(orderNo, txn)).isTrue();
        assertThat(releases.releaseCash(orderNo, txn)).isFalse();
        // 尚未接好原路退款渠道时，读写均关闭已付撤销，原订单和仓储待办保持不变。
        var paidPath = ORDERS + "/" + orderNo;
        assertThatThrownBy(() -> checkPayment(BUYER, orderNo, 1)).isInstanceOf(BizException.class)
                .hasMessageContaining("待支付");
        var paidDetail = body(200, send("GET", paidPath, null, buyerToken, null));
        assertThat(paidDetail.get("canCancel").asBoolean()).isFalse();
        var cancelUrl = paidPath + "/cancel?version=" + paidDetail.at("/order/version").asLong();
        assertThat(body(409, send("POST", cancelUrl, null, buyerToken, "qa-refunds-unavailable")).toString())
                .contains("原路退款服务暂不可用");
        assertState(orderNo, "TO_SHIP");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn WHERE order_no=?", Long.class, orderNo)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_status_log WHERE order_no=? AND to_status='TO_SHIP'
                """, Long.class, orderNo)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt WHERE bank_serial_no=?", Long.class, txn)).isOne();
        assertThatThrownBy(() -> releases.releaseCash(orderNo, "WX-OTHER")).isInstanceOf(BizException.class);
        verify(warehouse, never()).createFulfillment(any());
        assertThat(orderCommands.pendingFulfillments(null, 50)).containsExactly(orderNo);
        assertThat(orderCommands.pendingFulfillments(orderNo, 50)).isEmpty();
        assertThat(fulfillmentResult(orderNo)).isNull();
        // 总部缺仓只暂停推送，不回滚核销。恢复后先独立提交缺失的仓码，后续重试不可再改派。
        assertThat(dispatcher.dispatch(orderNo)).isFalse();
        assertState(orderNo, "TO_SHIP");
        assertThat(jdbc.queryForObject("SELECT status FROM finance_receivable WHERE order_no=?",
                String.class, orderNo)).isEqualTo("PAID");
        jdbc.update("UPDATE supply_warehouse SET status='ENABLED' WHERE warehouse_code='QA-WH-HQ'");
        assertThat(dispatcher.dispatch(orderNo)).isFalse();
        assertThat(jdbc.queryForList("""
                SELECT default_warehouse_code FROM trade_order_item WHERE order_no=? ORDER BY sku_code
                """, String.class, orderNo)).containsExactly("QA-WH-HQ", "QA-WH-LY");
        assertThat(jdbc.queryForObject("SELECT default_warehouse_code FROM trade_order_gift WHERE order_no=?",
                String.class, orderNo)).isEqualTo("QA-WH-HQ");
        assertThat(fulfillmentResult(orderNo)).isNull();
        verify(warehouse, never()).createFulfillment(any());

        // 已被其他操作关闭或已开始出库的订单，即使有遗留的待推记录，也不能补建。
        jdbc.update("UPDATE trade_order SET status='PARTIAL_SHIPPED' WHERE order_no=?", orderNo);
        assertThat(orderCommands.pendingFulfillments(null, 50)).isEmpty();
        assertThat(dispatcher.dispatch(orderNo)).isFalse();
        jdbc.update("UPDATE trade_order SET status='TO_SHIP',cancelled_at=UTC_TIMESTAMP(6) WHERE order_no=?", orderNo);
        assertThat(dispatcher.dispatch(orderNo)).isFalse();
        jdbc.update("UPDATE trade_order SET cancelled_at=NULL WHERE order_no=?", orderNo);
        verify(warehouse, never()).createFulfillment(any());

        // 仓储异常和错误回包均保留已核销的现金单，只能重试同一接单请求。
        var entered = new CountDownLatch(1);
        var proceed = new CountDownLatch(1);
        when(warehouse.createFulfillment(any()))
                .thenThrow(new IllegalStateException("仓储暂不可用"))
                .thenReturn(new OrderFulfillment.Progress(orderNo, OrderFulfillment.Stage.READY_TO_SHIP, List.of()))
                .thenAnswer(call -> {
                    entered.countDown();
                    assertThat(proceed.await(10, TimeUnit.SECONDS)).isTrue();
                    OrderFulfillment.Create command = call.getArgument(0);
                    return new OrderFulfillment.Progress(command.orderNo(), OrderFulfillment.Stage.READY_TO_SHIP,
                            command.lines().stream().map(l -> new OrderFulfillment.LineProgress(l.itemKind(), l.lineId(),
                                    "TASK-" + l.defaultWarehouseCode(), l.defaultWarehouseCode(), l.quantity(),
                                    l.quantity(), 0, 0, null)).toList());
                });
        assertThatThrownBy(() -> dispatcher.dispatch(orderNo)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> dispatcher.dispatch(orderNo)).isInstanceOf(BizException.class);
        assertThat(fulfillmentResult(orderNo)).isNull();
        assertThat(orderCommands.pendingFulfillments(null, 50)).containsExactly(orderNo);
        assertThat(releases.releaseCash(orderNo, txn)).isFalse();
        assertState(orderNo, "TO_SHIP");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt WHERE bank_serial_no=?", Long.class, txn)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM finance_receivable WHERE order_no=? AND status='PAID' AND deleted=0
                """, Long.class, orderNo)).isOne();
        var waiting = body(200, send("GET", ORDERS + "/" + orderNo, null, buyerToken, null));
        assertThat(waiting.at("/order/paymentStatus").asString()).isEqualTo("PAID");
        assertThat(waiting.at("/order/orderStatus").asString()).isEqualTo("PENDING_OUTBOUND");
        assertThat(waiting.get("canApplyInvoice").asBoolean()).isFalse();

        // 仓库响应尚未返回时，192 次并发补推均应跳过，不能再次进入仓库。
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> dispatcher.dispatch(orderNo));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                var attempts = java.util.stream.IntStream.range(0, 192)
                        .mapToObj(i -> pool.submit(() -> dispatcher.dispatch(orderNo))).toList();
                for (var attempt : attempts) assertThat(attempt.get(5, TimeUnit.SECONDS)).isFalse();
            } finally {
                proceed.countDown();
            }
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(dispatcher.dispatch(orderNo)).isFalse();
        assertThat(fulfillmentResult(orderNo)).isEqualTo("READY_TO_SHIP");
        assertThat(orderCommands.pendingFulfillments(null, 50)).isEmpty();
        var calls = ArgumentCaptor.forClass(OrderFulfillment.Create.class);
        verify(warehouse, times(3)).createFulfillment(calls.capture());
        var command = calls.getValue();
        assertThat(calls.getAllValues()).containsOnly(command);
        assertThat(command.requestKey()).isEqualTo("release-" + orderNo);
        assertThat(command.lines()).extracting(l -> l.skuCode() + "/" + l.defaultWarehouseCode())
                .containsExactlyInAnyOrder("QA-SKU-CASE/QA-WH-HQ", "QA-SKU-PIECE/QA-WH-LY", "QA-SKU-GIFT/QA-WH-HQ");
        // 仓间调拨即便已收货，也不能替代面向客户的出库回写或签收。
        jdbc.update("""
                INSERT INTO supply_transfer_order(id,transfer_no,from_warehouse_id,to_warehouse_id,status)
                VALUES (39893,'TF-QA-MULTI',39694,39695,'RECEIVED')
                """);
        var beforeShipment = body(200, send("GET", ADMIN_ORDERS + "/" + orderNo, null, adminToken, null));
        assertThat(beforeShipment.at("/order/orderStatus").asString()).isEqualTo("PENDING_OUTBOUND");
        assertThat(beforeShipment.at("/logistics/legs").isEmpty()).isTrue();
        assertThat(jdbc.queryForObject("SELECT SUM(shipped_qty) FROM trade_order_item WHERE order_no=?", Long.class, orderNo)).isZero();
        String invoices = "/api/mini/v1/finance/invoices";
        var request = Map.of("orderNos", List.of(orderNo), "title", "开票验收", "invoiceType", "VAT_NORMAL",
                "receiveEmail", "mixed@example.test");
        for (String code : List.of("QA-WH-LY", "QA-WH-HQ")) {
            var lines = command.lines().stream().filter(l -> code.equals(l.defaultWarehouseCode())).toList();
            String batch = "SHIP-" + code;
            var shipment = new TradeOrderShipments.Shipment(orderNo, batch, Instant.now(), 39691,
                    lines.stream().map(l -> new TradeOrderShipments.ShippedLine(l.itemKind(), l.lineId(), l.quantity())).toList());
            tx.executeWithoutResult(s -> {
                OrderShipmentFixture.save(jdbc, shipment, code);
                shipments.recordShipment(shipment);
            });
            boolean last = code.equals("QA-WH-HQ");
            assertState(orderNo, last ? "SHIPPED" : "PARTIAL_SHIPPED");
            if (!last) verifyPendingReminder(orderNo, buyerToken);
            assertThat(send("POST", invoices, request, buyerToken, "qa-early-" + code).statusCode()).isEqualTo(409);
            var accepted = new TradeOrderAcceptances.Acceptance(orderNo, batch, "ACK-" + code,
                    TradeOrderAcceptances.Mode.LOGISTICS, null, Instant.now(), List.of(),
                    lines.stream().map(l -> new TradeOrderAcceptances.AcceptedLine(l.itemKind(), l.lineId(), l.quantity(), 0)).toList());
            tx.executeWithoutResult(s -> assertThat(acceptances.recordAcceptance(accepted)).isTrue());
            assertState(orderNo, last ? "COMPLETED" : "PARTIAL_SHIPPED");
            var signed = body(200, send("GET", paidPath, null, buyerToken, null));
            assertThat(signed.at("/order/mine").asBoolean()).isTrue();
            assertThat(signed.get("financeConfirmed").asBoolean()).isTrue();
            assertThat(signed.get("canApplyInvoice").asBoolean()).as("签收仓 %s", code).isEqualTo(last);
        }
        assertThat(releases.releaseCash(orderNo, txn)).isFalse();
        assertThat(dispatcher.dispatch(orderNo)).isFalse();
        verify(warehouse, times(3)).createFulfillment(any());
        assertThat(body(200, send("GET", ORDERS + "/" + orderNo, null, buyerToken, null))
                .get("canApplyInvoice").asBoolean()).isTrue();
        // 同一张已完成订单核对到账边界。渠道早于建单一微秒、晚于数据库当前时间时不得放行开票。
        var ready = body(200, send("GET", ADMIN_ORDERS + "/" + orderNo, null, adminToken, null));
        assertThat(ready.at("/invoice/blockedReason").isNull()).isTrue();
        assertThat(ready.at("/order/paymentWarning").isNull()).isTrue();
        for (String boundary : List.of("before", "future")) {
            jdbc.update("""
                    UPDATE finance_payment_txn p JOIN trade_order o ON o.order_no=p.order_no
                    SET p.paid_at=IF(?='before',o.created_at - INTERVAL 1 MICROSECOND,UTC_TIMESTAMP(6) + INTERVAL 5 MINUTE)
                    WHERE p.id=39892
                    """, boundary);
            assertThat(body(200, send("GET", paidPath, null, buyerToken, null)).get("canApplyInvoice").asBoolean())
                    .as(boundary).isFalse();
            var blocked = body(200, send("GET", ADMIN_ORDERS + "/" + orderNo, null, adminToken, null));
            assertThat(blocked.at("/invoice/blockedReason").asString()).isEqualTo(InvoiceBlockReason.CASH_MISMATCH);
            assertThat(body(409, send("POST", invoices, request, buyerToken, "qa-time-" + boundary)).get("detail").asString())
                    .isEqualTo(InvoiceBlockReason.CASH_MISMATCH);
        }
        jdbc.update("""
                UPDATE finance_payment_txn p JOIN trade_order o ON o.order_no=p.order_no
                SET p.paid_at=o.created_at WHERE p.id=39892
                """);
        assertThat(body(200, send("GET", paidPath, null, buyerToken, null)).get("canApplyInvoice").asBoolean()).isTrue();
        jdbc.update("UPDATE finance_payment_txn SET status='RECONCILE_NEEDED' WHERE id=39894");
        var conflict = body(200, send("GET", ADMIN_ORDERS + "/" + orderNo, null, adminToken, null));
        assertThat(conflict.at("/order/paymentStatus").asString()).isEqualTo("PAID");
        assertThat(conflict.at("/order/paymentWarning").asString()).contains("支付渠道流水异常");
        assertThat(conflict.at("/invoice/blockedReason").asString())
                .isEqualTo(InvoiceBlockReason.CASH_MULTIPLE);
        assertThat(body(200, send("GET", ORDERS + "/" + orderNo, null, buyerToken, null))
                .get("canApplyInvoice").asBoolean()).isFalse();
        assertThat(body(409, send("POST", invoices, request, buyerToken, "qa-conflicting-payment")).get("detail").asString())
                .isEqualTo(conflict.at("/invoice/blockedReason").asString());
        jdbc.update("UPDATE finance_payment_txn SET status='CLOSED' WHERE id=39894");
        // 应收金额已足额核销，但核销凭据与微信到账号不同，列表、详情、开票提交必须一致。
        jdbc.update("UPDATE finance_receipt SET bank_serial_no='WX-DIFFERENT' WHERE bank_serial_no=?", txn);
        var mismatch = body(200, send("GET", ADMIN_ORDERS + "?keyword=" + orderNo, null, adminToken, null));
        assertThat(mismatch.at("/items/0/paymentWarning").asString()).contains("支付渠道流水异常");
        assertThat(body(200, send("GET", ORDERS + "/" + orderNo, null, buyerToken, null))
                .get("canApplyInvoice").asBoolean()).isFalse();
        body(409, send("POST", invoices, request, buyerToken, "qa-receipt-mismatch"));
        jdbc.update("UPDATE finance_receipt SET bank_serial_no=? WHERE bank_serial_no='WX-DIFFERENT'", txn);
        var result = body(200, send("POST", invoices, request, buyerToken, "qa-mixed-apply"));
        assertThat(result.get("requestNo").asString()).isNotBlank();
        String invoicePath = invoices + "/" + result.get("requestNo").asString();
        var issuedRequest = body(200, send("GET", invoicePath, null, buyerToken, null));
        for (String method : List.of("PUT", "DELETE")) {
            var rejected = send(method, invoicePath, Map.of(), buyerToken, "unsupported-" + method);
            var failure = body(405, rejected);
            assertThat(rejected.headers().firstValue("Allow").orElseThrow()).contains("GET").doesNotContain("PUT", "DELETE");
            assertThat(failure.get("traceId").asString()).isEqualTo(rejected.headers().firstValue("X-Trace-Id").orElseThrow());
            assertThat(failure.get("detail").asString()).contains("小程序不支持对该发票执行此操作");
            assertThat(body(200, send("GET", invoicePath, null, buyerToken, null))).isEqualTo(issuedRequest);
        }
        var detail = body(200, send("GET", ADMIN_ORDERS + "/" + orderNo, null, adminToken, null));
        assertThat(detail.at("/invoice/status").asString()).isEqualTo("PENDING");
        assertThat(detail.at("/order/paymentWarning").isNull()).isTrue();
        assertThat(detail.at("/logistics/signatureNo").isNull()).isTrue();
        assertThat(detail.at("/order/orderStatus").asString()).isEqualTo("COMPLETED");
        assertThat(detail.at("/order/paymentStatus").asString()).isEqualTo("PAID");
        var mine = body(200, send("GET", ORDERS + "/" + orderNo, null, buyerToken, null));
        assertThat(mine.get("canApplyInvoice").asBoolean()).isFalse();
        assertThat(mine.get("invoiceRequestNo").asString()).isEqualTo(result.get("requestNo").asString());
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order o
                JOIN finance_invoice_order i ON i.order_no=o.order_no AND i.deleted=0
                JOIN finance_invoice_request r ON r.request_no=i.request_no AND r.deleted=0
                WHERE o.order_no=? AND o.status='COMPLETED' AND r.status='PENDING'
                  AND i.applied_amount=o.payable_amount AND r.total_amount=i.applied_amount
                """, Long.class, orderNo)).isOne();
        for (var response : List.of(detail, mine)) {
            assertThat(response.get("items").valueStream().map(i -> i.get("itemStatus").asString()).toList())
                    .containsExactly("SIGNED", "SIGNED", "SIGNED");
        }
    }

    private String fulfillmentResult(String orderNo) {
        return jdbc.queryForObject("""
                SELECT JSON_UNQUOTE(result_json) FROM trade_order_admin_request
                WHERE actor_id=0 AND action_code='CREATE_FULFILLMENT' AND request_key=? AND deleted=0
                """, String.class, orderNo);
    }

    private void verifyPendingReminder(String no, String token) throws Exception {
        String path = ORDERS + "/" + no;
        var order = body(200, send("GET", path, null, token, null)).get("order");
        String url = path + "/reminders?version=" + order.get("version").asLong();
        for (int i = 0; i < 2; i++) {
            assertThat(send("POST", url, null, token, "qa-remind-partial").statusCode()).isEqualTo(204);
        }
        assertThat(send("POST", url, null, token, "qa-remind-stale").statusCode()).isEqualTo(409);
        Long id = jdbc.queryForObject("SELECT id FROM trade_order WHERE order_no=?", Long.class, no);
        Long key = jdbc.queryForObject("""
                SELECT id FROM trade_order_admin_request WHERE action_code='WAREHOUSE_REMINDER'
                AND request_key LIKE CONCAT(?,':%') AND result_json IS NULL
                """, Long.class, no);
        org.mockito.Mockito.doReturn(List.of(new OrderWarehouseTask(id, "QA-LY", "已发仓"),
                new OrderWarehouseTask(id, "QA-HQ", "待发仓"))).when(routing).tasks(Map.of(id, no));
        // 模拟仓储按任务状态去重。第一次已受理但回执丢失，第二次串回执，第三次正确回查。
        var notified = new java.util.HashSet<String>();
        var attempt = new java.util.concurrent.atomic.AtomicInteger();
        when(reminderChannel.remindPending(key.toString(), no, List.of("QA-LY","QA-HQ"))).thenAnswer(call -> {
            List<String> tasks = call.getArgument(2);
            tasks.stream().filter("QA-HQ"::equals).forEach(task -> notified.add(key + "-" + task));
            return switch (attempt.incrementAndGet()) {
                case 1 -> throw new IllegalStateException("模拟回执丢失");
                case 2 -> new WarehouseReminderDelivery.Receipt("OTHER", "QA-OTHER");
                default -> new WarehouseReminderDelivery.Receipt(key.toString(), "QA-OK");
            };
        });
        try {
            for (int i = 0; i < 4; i++) reminders.deliver();
        } finally {
            org.mockito.Mockito.reset(routing);
        }
        assertThat(attempt).hasValue(3);
        assertThat(notified).containsExactly(key + "-QA-HQ");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_admin_request WHERE id=? AND result_json->>'$.status'='ACCEPTED'
                    AND result_json->>'$.receiptNo'='QA-OK'
                """, Long.class, key)).isOne();
    }

    private void assertState(String orderNo, String expected) {
        assertThat(jdbc.queryForObject("SELECT status FROM trade_order WHERE order_no=?", String.class, orderNo))
                .isEqualTo(expected);
    }

    private static void assertCartConflict(JsonNode response) {
        assertThat(response.get("code").asString()).isEqualTo("STATE_CONFLICT");
        assertThat(response.at("/quoteToken").isMissingNode()).isTrue();
    }

    private String tokenFor(long buyer) {
        byte[] opaque = new byte[32];
        new SecureRandom().nextBytes(opaque);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(opaque);
        tokens.opsForValue().set("rigour:mall:auth:mini:token:" + token, buyer + "|1", Duration.ofMinutes(20));
        return token;
    }

    private long countOrders() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM trade_order WHERE user_no='QA-CHECKOUT-BUYER'", Long.class);
    }

    private static String quoteToken(JsonNode quote) {
        String token = quote.get("quoteToken").asString();
        assertThat(token).matches("[A-Za-z0-9_-]{43}\\.[A-Za-z0-9_-]{43}");
        return token;
    }

    private static Map<String, Object> purchase(int cases, int pieces) {
        return Map.of("addressId", Long.toString(ADDRESS), "settlementMode", "CASH",
                "items", List.of(
                        Map.of("offerId", CASE_OFFER, "skuCode", "QA-SKU-CASE", "quantity", cases),
                        Map.of("offerId", PIECE_OFFER, "skuCode", "QA-SKU-PIECE", "quantity", pieces)),
                "promotionSelectionIds", List.of(GIFT_RULE));
    }

    private static Map<String, Object> submission(Map<String, Object> purchase, String quote, String note) {
        var submit = new LinkedHashMap<>(purchase);
        submit.remove("promotionSelectionIds");
        submit.put("quoteToken", quote);
        if (note != null) {
            submit.put("buyerNote", note);
        }
        return submit;
    }

    private HttpResponse<String> send(String method, String path, Map<String, ?> data, String token, String key)
            throws Exception {
        return http.send(request(method, path, data, token, key), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String method, String path, Map<String, ?> data, String token, String key) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(20));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        if (data != null) {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(data)));
        } else {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return request.build();
    }

    private JsonNode body(int status, HttpResponse<String> response) {
        assertThat(response.statusCode()).as("HTTP trace %s", response.headers().firstValue("X-Trace-Id"))
                .isEqualTo(status);
        return json.readTree(response.body());
    }

    private static void assertMoney(JsonNode body, String path, String amount) {
        assertThat(body.at(path).isNumber()).isTrue();
        assertThat(new BigDecimal(body.at(path).asString())).isEqualByComparingTo(amount);
    }

    private void seed() {
        jdbc.update("""
                INSERT INTO identity_user (id,user_no,display_name,verified_phone,phone_verified_at)
                VALUES (39601,'QA-CHECKOUT-BUYER','结算验收买家','13800000051',UTC_TIMESTAMP(6)),
                       (39602,'QA-CHECKOUT-OTHER','非本单验收买家','13800000052',UTC_TIMESTAMP(6))
                """);
        jdbc.update("""
                INSERT INTO customer_user_address
                    (id,user_id,receiver_name,receiver_phone,province_code,city_code,district_code,detail_address)
                VALUES (39611,39601,'结算验收收件人','13800000053','410000','410300','410311','结算验收测试地址')
                """);
        jdbc.update("""
                INSERT INTO iam_unit (id,code,name,kind)
                VALUES (39691,'QA-WH-HQ','结算验收总部仓','WAREHOUSE'),
                       (39692,'QA-WH-LY','结算验收洛阳仓','WAREHOUSE'),
                       (39693,'QA-WH-LY-SECOND','结算验收洛阳二仓','WAREHOUSE')
                """);
        jdbc.update("""
                INSERT INTO supply_warehouse (id,warehouse_code,name,warehouse_type,iam_unit_id,province_code,city_code,status)
                VALUES (39694,'QA-WH-HQ','结算验收总部仓','HQ',39691,'410000','410100','ENABLED'),
                       (39695,'QA-WH-LY','结算验收洛阳仓','REGIONAL',39692,'410000','410300','ENABLED'),
                       (39696,'QA-WH-LY-SECOND','结算验收洛阳二仓','REGIONAL',39693,'410000','410300','DISABLED')
                """);
        jdbc.update("""
                INSERT INTO supply_fulfillment_policy (id,policy_version,hq_only_categories_json,effective_at)
                VALUES (39697,'QA-CHECKOUT-ROUTE',JSON_ARRAY('QA-CHECKOUT-PARENT'),UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
        jdbc.update("""
                INSERT INTO catalog_category (id,code,name,parent_code,level,status,published)
                VALUES (39617,'QA-CASE-ACCESSORY','球具配件',NULL,1,'ENABLED',1),
                       (39618,'QA-CHECKOUT-PARENT','台呢及台布',NULL,1,'ENABLED',1),
                       (39619,'QA-GIFT-CATEGORY','清洁耗材',NULL,1,'ENABLED',1),
                       (39620,'QA-CHECKOUT-CATEGORY','色卡样品','QA-CHECKOUT-PARENT',2,'ENABLED',1)
                """);
        jdbc.update("""
                INSERT INTO catalog_spu (id,code,name,category_code,master_status)
                VALUES (39621,'QA-SPU-CASE','训练台呢整箱色卡','QA-CHECKOUT-CATEGORY','ACTIVE'),
                       (39622,'QA-SPU-PIECE','验收单件球套','QA-CASE-ACCESSORY','ACTIVE'),
                       (39623,'QA-SPU-GIFT','验收买赠清洁布','QA-GIFT-CATEGORY','ACTIVE')
                """);
        jdbc.update("""
                INSERT INTO catalog_sku
                    (id,product_code,sku_code,spec_summary,base_price,pieces_per_box,sale_uom,min_sale_qty)
                VALUES (39631,'QA-SPU-CASE','QA-SKU-CASE','六件装',12.50,6,'BOX',2),
                       (39632,'QA-SPU-PIECE','QA-SKU-PIECE','标准款',20.00,1,'PIECE',1),
                       (39633,'QA-SPU-GIFT','QA-SKU-GIFT','赠品单张',5.00,1,'PIECE',1)
                """);
        jdbc.update("""
                INSERT INTO catalog_listing
                    (id,sale_product_no,channel_code,product_code,sku_code,display_title,sale_price,
                     status,sale_unit_mode,box_qty,case_pack_qty,description,first_published_at,published_at)
                VALUES (39641,?,'MINI_PROGRAM','QA-SPU-CASE','QA-SKU-CASE',
                        '训练台呢整箱色卡',12.50,'ON_SALE','CASE',6,6,'整箱售卖',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (39642,?,'MINI_PROGRAM','QA-SPU-PIECE','QA-SKU-PIECE',
                        '验收单件球套',20.00,'ON_SALE','SINGLE',1,1,'单件售卖',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, CASE_OFFER, PIECE_OFFER);
        jdbc.update("""
                INSERT INTO catalog_promo_gift_rule
                    (id,rule_no,channel_code,rule_type,rule_name,rule_status,min_order_amount,enabled,activated_time)
                VALUES (39651,?,'MINI_PROGRAM','PRODUCT_GIFT','折前满额且买满两箱赠布','ACTIVE',160.00,1,'2025-01-01')
                """, GIFT_RULE);
        jdbc.update("""
                INSERT INTO catalog_promo_gift_rule_item (id,rule_no,item_role,sku_code,quantity,unit_mode,pack_qty)
                VALUES (39652,?,'CONDITION','QA-SKU-CASE',2,'CASE',6),
                       (39653,?,'GIFT','QA-SKU-GIFT',1,'SINGLE',1)
                """, GIFT_RULE, GIFT_RULE);
        jdbc.update("""
                INSERT INTO catalog_cash_discount_rule
                    (id,rule_code,name,province_codes_json,city_codes_json,min_order_amount,
                     sales_min_rate_bps,sales_max_rate_bps,valid_from,valid_to,enabled)
                VALUES (39661,'CD39661','全国销售授权',NULL,NULL,100,9000,9900,'2025-01-01','2099-01-01',1),
                       (39662,'CD39662','洛阳销售授权',JSON_ARRAY('410000'),JSON_ARRAY('410300'),190,
                        7000,8000,'2025-01-01','2099-01-01',1),
                       (39663,'CD39663','仅外省销售授权',JSON_ARRAY('440000'),NULL,100,5000,9900,'2025-01-01','2099-01-01',1),
                       (39664,'CD39664','已过期授权',NULL,NULL,100,1000,9900,'2025-01-01','2025-02-01',1),
                       (39665,'CD39665','其他市销售授权',JSON_ARRAY('410000'),JSON_ARRAY('410100'),100,
                        5000,9900,'2025-01-01','2099-01-01',1)
                """);
        jdbc.update("""
                INSERT INTO trade_policy_version (id,policy_version,pay_timeout_minutes,effective_at)
                VALUES (39671,'QA-CHECKOUT-POLICY',30,'2025-01-01')
                """);
    }
}
