package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import com.rigour.mall.catalog.api.CategoryDirectory;
import com.rigour.mall.catalog.api.CategoryDirectory.CategorySaveCommand;
import com.rigour.mall.catalog.api.CategoryDirectory.CategoryStatus;
import com.rigour.mall.config.RedisTokenService;
import com.rigour.mall.customer.api.CheckoutAddress;
import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.identity.api.StaffPlatform;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 仅替换会员身份和地址来源。商品、货架、购物车、订单和应收均由业务接口生成。 */
@Testcontainers
@ActiveProfiles("local")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
class MiniCartPackWorkflowTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");
    @Container static final GenericContainer<?> redis = new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final String CART = "/api/mini/v1/trade/cart";
    private static final String ORDERS = "/api/mini/v1/trade/orders";
    private static final String ADMIN = "/api/admin/v1/";
    private static final String LISTINGS = ADMIN + "catalog/listings";
    private static final String IMAGE = "catalog/pack-test.png";

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", mysql::getJdbcUrl);
        p.add("spring.datasource.username", mysql::getUsername);
        p.add("spring.datasource.password", mysql::getPassword);
        p.add("spring.data.redis.host", redis::getHost);
        p.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        p.add("spring.flyway.enabled", () -> "true");
        p.add("mall.dev.username", () -> "developer");
        p.add("mall.dev.password", () -> PASSWORD);
    }

    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired CategoryDirectory categories;
    @Autowired StaffPlatform staff;
    @MockitoSpyBean RedisTokenService tokens;
    @MockitoBean CheckoutBuyerReads buyers;
    @MockitoBean CheckoutCustomerReads customers;
    private final HttpClient http = HttpClient.newHttpClient();
    private final String member = UUID.randomUUID().toString();
    private String admin;
    private String sku;
    private String offer;

    @Test
    void stalePackBlocksCartEvenWhenTheRequestedPartFits() throws Exception {
        prepare(89701L);
        var orderCount = jdbc.queryForObject("SELECT COUNT(*) FROM trade_order", Long.class);
        var receivableCount = jdbc.queryForObject("SELECT COUNT(*) FROM finance_receivable", Long.class);
        var added = call("POST", CART + "/items", item(3), 200);
        assertThat(added.at("/items/0/baseUnitQuantity").asInt()).isEqualTo(36);
        var quote = call("POST", ORDERS + "/quote", purchase(), 200);
        assertThat(quote.get("goodsAmount").decimalValue()).isEqualByComparingTo("240.00");

        // 商品仍在售。原 36 件无法折成新的整箱，即使本次只买 2 箱、件数足够也不可结算。
        changePack(2, 10);
        var invalid = call("GET", CART, null, 200);
        assertThat(invalid.at("/items/0/available").asBoolean()).isFalse();
        assertThat(invalid.at("/items/0/unavailableReason").asString()).contains("箱规");
        assertThat(invalid.path("selectedQuantity").asLong()).isZero();
        assertThat(submit(quote, 409).path("code").asString()).isEqualTo("QUOTE_CHANGED");
        var blocked = call("POST", ORDERS + "/quote", purchase(), 409);
        assertThat(blocked.path("reasonCode").asString()).isEqualTo("71000006");
        var direct = new HashMap<>(purchase());
        direct.put("source", "DIRECT");
        assertThat(call("POST", ORDERS + "/quote", direct, 200).path("goodsAmount").decimalValue())
                .isEqualByComparingTo("200.00");
        assertThat(call("GET", CART, null, 200).get("cartRevision")).isEqualTo(invalid.get("cartRevision"));
        assertThat(jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE sku_code=?", Integer.class, sku))
                .isEqualTo(36);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order", Long.class)).isEqualTo(orderCount);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receivable", Long.class))
                .isEqualTo(receivableCount);

        // 用户按现箱规重新确认 3 箱，再结算其中 2 箱，仍应保留 1 箱。
        var edit = Map.of("itemId", invalid.at("/items/0/itemId").asString(),
                "version", invalid.at("/items/0/version").asString(), "quantity", 3);
        call("PATCH", CART + "/items", Map.of("items", List.of(edit)), 200);
        var current = call("POST", ORDERS + "/quote", purchase(), 200);
        var order = submit(current, 201);
        assertThat(order.path("payableAmount").decimalValue()).isEqualByComparingTo("200.00");
        var number = order.path("orderNo").asString();
        assertThat(jdbc.queryForObject("SELECT ordered_qty FROM trade_order_item WHERE order_no=?",
                Integer.class, number)).isEqualTo(20);
        assertThat(jdbc.queryForObject("SELECT receivable_amount FROM finance_receivable WHERE order_no=?",
                BigDecimal.class, number)).isEqualByComparingTo("200.00");
        var remaining = call("GET", CART, null, 200);
        assertThat(remaining.at("/items/0/quantity").asInt()).isOne();
        assertThat(remaining.at("/items/0/baseUnitQuantity").asInt()).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE sku_code=?", Integer.class, sku))
                .isEqualTo(10);

        // 仍可整除，但换算后的整行超过 100 万个销售单位，同样不能绕过失效标记。
        call("POST", CART + "/items", item(100_000), 200);
        changePack(3, 1);
        var overflow = call("GET", CART, null, 200);
        assertThat(overflow.at("/items/0/available").asBoolean()).isFalse();
        assertThat(overflow.at("/items/0/baseUnitQuantity").asInt()).isEqualTo(1_000_010);
        call("POST", ORDERS + "/quote", purchase(), 409);
    }

    @Test
    void priceIncreaseCannotHideAnInvalidLineBehindASmallerCheckout() throws Exception {
        var product = prepare(89703L);
        var added = call("POST", CART + "/items", item(3), 200);
        var originalRevision = added.path("cartRevision");

        // 每件 4×10^14 元，原 36 件已超出金额上限，本次 24 件仍在范围内。
        changePrice(product, new BigDecimal("400000000000000.00"));
        var invalid = call("GET", CART, null, 200);
        assertThat(invalid.at("/items/0/available").asBoolean()).isFalse();
        assertThat(invalid.at("/items/0/unavailableReason").asString()).contains("金额");
        var direct = new HashMap<>(purchase());
        direct.put("source", "DIRECT");
        assertThat(call("POST", ORDERS + "/quote", direct, 200).path("goodsAmount").decimalValue())
                .isEqualByComparingTo("9600000000000000.00");
        var blocked = call("POST", ORDERS + "/quote", purchase(), 409);
        assertThat(blocked.path("reasonCode").asString()).isEqualTo("71000006");
        assertThat(call("GET", CART, null, 200).get("cartRevision")).isEqualTo(originalRevision);
        assertThat(jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE sku_code=?", Integer.class, sku))
                .isEqualTo(36);
    }

    @Test
    void oversizedAmountAfterQuotingRequiresRequoteAndCannotCreateAnOrder() throws Exception {
        var product = prepare(89705L);
        var cart = call("POST", CART + "/items", item(2), 200);
        var quote = call("POST", ORDERS + "/quote", purchase(), 200);
        var orders = jdbc.queryForObject("SELECT COUNT(*) FROM trade_order", Long.class);
        var receivables = jdbc.queryForObject("SELECT COUNT(*) FROM finance_receivable", Long.class);
        changePrice(product, new BigDecimal("500000000000000.00"));
        assertThat(submit(quote, 409).path("reasonCode").asString()).isEqualTo("71000215");
        assertThat(call("POST", ORDERS + "/quote", purchase(), 400).path("reasonCode").asString()).isEqualTo("71000148");
        var after = call("GET", CART, null, 200);
        assertThat(after.at("/items/0/available").asBoolean()).isFalse();
        assertThat(after.get("cartRevision")).isEqualTo(cart.get("cartRevision"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order", Long.class)).isEqualTo(orders);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receivable", Long.class)).isEqualTo(receivables);
    }

    @Test
    void newPackDividesTheWholeLineAndPermitsPartialCheckout() throws Exception {
        prepare(89704L);
        call("POST", CART + "/items", item(3), 200);
        changePack(2, 6);
        var updated = call("GET", CART, null, 200);
        assertThat(updated.at("/items/0/available").asBoolean()).isTrue();
        assertThat(updated.at("/items/0/quantity").asInt()).isEqualTo(6);
        var order = submit(call("POST", ORDERS + "/quote", purchase(), 200), 201);
        var number = order.path("orderNo").asString();
        assertThat(order.path("payableAmount").decimalValue()).isEqualByComparingTo("120.00");
        assertThat(jdbc.queryForObject("SELECT ordered_qty FROM trade_order_item WHERE order_no=?",
                Integer.class, number)).isEqualTo(12);
        assertThat(jdbc.queryForObject("SELECT receivable_amount FROM finance_receivable WHERE order_no=?",
                BigDecimal.class, number)).isEqualByComparingTo("120.00");
        assertThat(jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE sku_code=?", Integer.class, sku))
                .isEqualTo(24);
        assertThat(call("GET", CART, null, 200).at("/items/0/quantity").asInt()).isEqualTo(4);
    }

    private JsonNode prepare(long buyerId) throws Exception {
        var buyer = new CheckoutBuyer(buyerId, "PACK-" + buyerId, "130000" + buyerId,
                LocalDateTime.now(ZoneOffset.UTC), 1L);
        doReturn(new RedisTokenService.MiniTokenSession(buyer.userId(), buyer.version()))
                .when(tokens).resolveMiniToken(member);
        when(buyers.findActiveBuyer(buyer.userId())).thenReturn(buyer);
        when(buyers.lockActiveBuyer(buyer.userId())).thenReturn(buyer);
        when(customers.purchaseClubs(buyer.userId(), buyer.verifiedPhone())).thenReturn(List.of());
        when(customers.personalAddress(eq(buyer.userId()), eq(89702L), anyBoolean())).thenReturn(
                new CheckoutAddress(89702L, "测试", buyer.verifiedPhone(), "110000", "110100", "110101", "测试地址", 1L));
        admin = call("POST", ADMIN + "auth/login", Map.of("username", "developer", "password", PASSWORD), 200)
                .get("accessToken").asString();
        var cat = categories.create(new CategorySaveCommand(null, "测试箱规" + buyerId, "测试", "测试", "images/cloth.jpg",
                "测试", null, 0, null, null, CategoryStatus.ENABLED, false), staff.access("developer").id());
        call("PUT", ADMIN + "catalog/categories/" + cat.id() + "/publish", Map.of("version", 1, "published", true), 200);
        var spec = Map.of("specSummary", "测试球", "basePrice", 10, "piecesPerBox", 12,
                "saleUom", "PIECE", "minSaleQty", 1, "status", "ENABLED");
        var product = call("POST", ADMIN + "catalog/products", Map.of("name", "测试球" + buyerId, "unitName", "件",
                "categoryId", Long.toString(cat.id()), "enabled", true, "masterStatus", "ACTIVE", "boxRatio", 12,
                "description", "测试球", "imageKey", IMAGE, "skus", List.of(spec)), 201);
        var code = product.at("/product/code").asString();
        sku = product.at("/skus/0/skuCode").asString();
        var draft = call("POST", LISTINGS, Map.of("productCode", code, "skuCode", sku, "status", "PENDING",
                "saleUnitMode", "CASE", "boxQty", 12, "casePackQty", 12, "description", "测试球",
                "imageFileKeys", List.of(IMAGE)), 201);
        offer = draft.path("saleProductNo").asString();
        call("PATCH", LISTINGS + "/" + offer + "/status", Map.of("version", 1, "status", "ON_SALE"), 200);
        return product;
    }

    private void changePrice(JsonNode product, BigDecimal price) throws Exception {
        var spec = Map.of("id", product.at("/skus/0/id").asString(), "skuCode", sku,
                "specSummary", "测试球", "basePrice", price, "piecesPerBox", 12, "saleUom", "PIECE",
                "minSaleQty", 1, "status", "ENABLED");
        var body = Map.of("version", product.at("/product/version").asLong(),
                "categoryId", product.at("/product/categoryId").asString(), "name", product.at("/product/name").asString(),
                "unitName", "件", "description", "测试球", "imageKey", IMAGE, "boxRatio", 12, "skus", List.of(spec));
        var updated = call("PUT", ADMIN + "catalog/products/" + product.at("/product/id").asString(), body, 200);
        assertThat(updated.at("/skus/0/basePrice").decimalValue()).isEqualByComparingTo(price);
    }

    private void changePack(int version, int size) throws Exception {
        call("PUT", LISTINGS + "/" + offer, Map.of("version", version, "saleUnitMode", "CASE", "boxQty", size,
                "casePackQty", size, "description", "测试球", "imageFileKeys", List.of(IMAGE)), 200);
    }

    private Map<String, Object> item(int quantity) {
        return Map.of("offerId", offer, "skuCode", sku, "quantity", quantity);
    }

    private Map<String, Object> purchase() {
        return Map.of("source", "CART", "settlementMode", "CASH", "addressId", "89702", "items", List.of(item(2)));
    }

    private JsonNode submit(JsonNode quote, int expected) throws Exception {
        var body = new HashMap<>(purchase());
        body.put("quoteToken", quote.get("quoteToken").asString());
        return call("POST", ORDERS, body, expected);
    }

    private JsonNode call(String method, String path, Object body, int expected) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(20)).header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        String token = path.startsWith(ADMIN) ? admin : member;
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        var result = json.readTree(response.body());
        assertThat(response.statusCode()).as("%s %s %s", method, path, result.path("detail").asString(""))
                .isEqualTo(expected);
        return result;
    }
}
