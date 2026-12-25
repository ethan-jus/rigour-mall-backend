package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.identity.api.StaffPlatform.Access;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.usecase.trade.ManageOrderQueries;
import com.rigour.mall.usecase.trade.OrderListCriteria;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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
@ExtendWith(OutputCaptureExtension.class)
@ActiveProfiles("local")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminOrderReadWorkflowTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");
    @Container static final GenericContainer<?> redis = new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);
    private static final String ORDERS = "/api/admin/v1/trade/orders";
    private static final String NEW_ORDER_NO = "DD126160017817604097";
    private static final String HISTORICAL_ORDER_NO = "DD36201";
    private static final String PASSWORD = UUID.randomUUID().toString();

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("mall.dev.username", () -> "qa-order-reader");
        properties.add("mall.dev.password", () -> PASSWORD);
    }

    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired ManageOrderQueries queries;
    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void returnsAuthorizedOrderListAndActualRelatedDetail(CapturedOutput output) throws Exception {
        seed();
        assertThat(get(ORDERS, null).statusCode()).isEqualTo(401);
        var limited = new Actor(new Access(8L, "qa", "局部权限", 1, false, List.of(), Set.of(), Set.of(),
                Map.of("orders", Scope.SELF)), "127.0.0.1");
        var empty = new OrderListCriteria(null, null, null, null, null, null, null, false, 1, 20);
        assertThatThrownBy(() -> queries.list(limited, empty)).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> queries.detail(limited, HISTORICAL_ORDER_NO, null)).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        var credentials = json.writeValueAsString(Map.of("username", "qa-order-reader", "password", PASSWORD));
        var login = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/admin/v1/auth/login"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(credentials)).build();
        String token = body(200, client.send(login, HttpResponse.BodyHandlers.ofString())).get("accessToken").asString();
        var first = body(200, get(ORDERS + "?page=1&size=1", token));
        assertOrderNumber(first.at("/items/0/orderNo"), NEW_ORDER_NO);
        var newOrder = body(200, get(ORDERS + "?keyword=" + NEW_ORDER_NO, token));
        assertThat(newOrder.get("total").asLong()).isEqualTo(1);
        assertOrderNumber(newOrder.at("/items/0/orderNo"), NEW_ORDER_NO);
        assertThat(newOrder.at("/items/0/invoiceStatus").asString()).isEqualTo("ISSUED");
        assertThat(first.get("size").asInt()).isEqualTo(1);
        assertThat(first.at("/stats/orderCount").asLong()).isEqualTo(4);
        assertThat(new BigDecimal(first.at("/stats/totalPayableAmount").asString())).isEqualByComparingTo("961.20");

        assertThat(first.at("/stats/pendingPaymentOrderCount").asLong()).isEqualTo(2);
        assertThat(first.at("/stats/waitingCreditOrderCount").asLong()).isEqualTo(1);
        assertThat(first.at("/stats/paidOrderCount").asLong()).isEqualTo(2);
        assertThat(first.at("/stats/releasedCreditOrderCount").asLong()).isEqualTo(1);
        var waitingOutbound = body(200, get(ORDERS + "?displayStatus=PENDING_OUTBOUND&paymentStatus=UNPAID", token));
        assertThat(waitingOutbound.get("total").asLong()).isEqualTo(1);
        assertThat(waitingOutbound.at("/items/0/orderNo").asString()).isEqualTo("DD36202");
        assertThat(get(ORDERS + "?displayStatus=PENDING_PAYMENT", token).statusCode()).isEqualTo(400);
        var personal = body(200, get(ORDERS + "?keyword=" + HISTORICAL_ORDER_NO, token));
        assertOrderNumber(personal.at("/items/0/orderNo"), HISTORICAL_ORDER_NO);
        var historicalOrder = body(200, get(ORDERS + "/" + HISTORICAL_ORDER_NO, token));
        assertOrderNumber(historicalOrder.at("/order/orderNo"), HISTORICAL_ORDER_NO);
        assertThat(historicalOrder.at("/order/sourceName").isNull()).isTrue();
        // 已接入真实仓储服务，历史关闭单无履约任务。未接入的降级场景另见 OrderFulfillmentQueryTest。
        assertThat(historicalOrder.at("/fulfillment/stage").asString()).isEqualTo("NOT_STARTED");
        assertThat(historicalOrder.at("/fulfillment/lines").size()).isZero();
        assertThat(personal.get("total").asLong()).isEqualTo(1);
        assertThat(personal.at("/items/0/clubName").isNull()).isTrue();
        assertThat(personal.at("/items/0/orderStatus").isNull()).isTrue();
        var expectedDay = body(200, get(ORDERS + "?orderDate=2026-12-15&keyword=%E4%BF%B1%E4%B9%90%E9%83%A8", token));
        assertThat(expectedDay.get("total").asLong()).isEqualTo(2);
        var pendingCredit = body(200, get(ORDERS + "?settlementMode=CREDIT&paymentStage=RELEASED"
                + "&paymentStatus=UNPAID&collectionGroup=OUTSTANDING", token));
        assertThat(pendingCredit.get("total").asLong()).isEqualTo(1);
        assertThat(pendingCredit.at("/items/0/orderNo").asString()).isEqualTo("DD36202");
        assertThat(pendingCredit.at("/items/0/paymentStage").asString()).isEqualTo("RELEASED");
        assertThat(pendingCredit.at("/items/0/paymentStatus").asString()).isEqualTo("UNPAID");
        var noAgreement = pendingCredit.at("/items/0/paymentWarning").asString();
        assertThat(noAgreement).contains("合同").doesNotContain("收款记录");
        assertThat(body(200, get(ORDERS + "/DD36202", token)).at("/order/paymentWarning").asString())
                .isEqualTo(noAgreement);
        assertThat(pendingCredit.at("/items/0/orderStatus").asString()).isEqualTo("PENDING_OUTBOUND");
        assertThat(pendingCredit.at("/items/0/goods/quantity").asLong()).isEqualTo(3);
        var paid = body(200, get(ORDERS + "?paymentStatus=PAID", token));
        assertThat(paid.get("total").asLong()).isEqualTo(2);
        assertOrderNumber(paid.at("/items/1/orderNo"), HISTORICAL_ORDER_NO);
        assertThat(paid.at("/items/1/displayStatus").isNull()).isTrue();
        assertThat(paid.at("/items/1/paymentStatus").asString()).isEqualTo("PAID");

        var waiting = body(200, get(ORDERS + "/DD36204", token));
        assertOrderNumber(waiting.at("/order/orderNo"), "DD36204");
        assertThat(waiting.at("/order/orderType").asString()).isEqualTo("PERSONAL");
        assertThat(waiting.at("/order/orderTypeName").asString()).isEqualTo("个人订单");
        assertThat(waiting.at("/invoice/businessType").isNull()).isTrue();
        assertThat(waiting.at("/invoice/status").asString()).isEqualTo("NOT_APPLIED");
        assertThat(waiting.at("/invoice/appliedAt").isNull()).isTrue();
        assertThat(waiting.at("/invoice/issuedAt").isNull()).isTrue();
        assertThat(waiting.at("/invoice/blockedReason").asString()).isEqualTo("订单尚未确认付款，请在支付成功并全部签收后申请开票");
        assertThat(waiting.at("/payment/refundStatus").asString()).isEqualTo("NOT_REQUIRED");
        assertThat(waiting.at("/order/displayStatus").isNull()).isTrue();
        assertThat(waiting.at("/order/paymentStatus").asString()).isEqualTo("UNPAID");
        // 鹰眼同号退款不能污染本单提示。
        assertThat(waiting.at("/order/paymentWarning").isNull()).isTrue();
        var paymentNode = assertCurrentNode(waiting, "待支付");
        assertThat(paymentNode.get("occurredAt").asString()).isEqualTo("2026-12-14T15:58:00Z");
        assertThat(paymentNode.get("summary").asString()).isEqualTo("再次等待付款");
        assertThat(paymentNode.get("actorName").asString()).isEqualTo("系统");
        assertThat(waiting.at("/logs/0/summary").asString()).isEqualTo("创建待付款订单");
        assertThat(waiting.at("/logs/0/status").asString()).isEqualTo("DONE");
        assertThat(waiting.at("/logs/1/summary").asString()).isEqualTo("再次等待付款");
        assertThat(assertCurrentNode(body(200, get(ORDERS + "/DD36202", token)), "待出库")
                .get("occurredAt").isNull()).isTrue();

        var response = get(ORDERS + "/" + NEW_ORDER_NO + "?focusAfterSaleNo=QA-AS-ONE", token);
        assertThat(response.headers().firstValue("X-Trace-Id")).isPresent();
        var detail = body(200, response);
        assertOrderNumber(detail.at("/order/orderNo"), NEW_ORDER_NO);
        assertThat(detail.at("/order/settlementMode").asString()).isEqualTo("CREDIT");
        assertThat(detail.at("/order/orderType").asString()).isEqualTo("CLUB");
        assertThat(detail.at("/order/orderTypeName").asString()).isEqualTo("俱乐部订单");
        assertThat(detail.at("/order/orderStatus").asString()).isEqualTo("COMPLETED");
        assertThat(detail.at("/buyerAndShipping/receiverPhone").asString()).isEqualTo("138****0000");
        assertThat(detail.at("/items/0/productName").asString()).isEqualTo("成交台球巧粉");
        assertThat(detail.at("/items/0/orderItemId").isString()).isTrue();
        assertThat(detail.at("/items/0/itemStatus").asString()).isEqualTo("AFTER_SALE_COMPLETED");
        assertThat(detail.at("/items/0/afterSaleNo").asString()).isEqualTo("QA-AS-ONE");
        assertThat(detail.at("/items/0/warehouseNames/0").asString()).isEqualTo("联调发货仓");
        assertThat(detail.at("/logistics/legs/0/shipmentNo").asString()).isEqualTo("QA-SHIP-ONE");
        assertThat(detail.at("/logistics/signStatus").asString()).isEqualTo("SIGNED");
        assertThat(detail.at("/logistics/legs/0/status").asString()).isEqualTo("ACCEPTED");
        assertThat(detail.at("/logistics/legs/0/acceptanceNo").asString()).isEqualTo("QA-ACK-ONE");
        assertThat(detail.at("/logistics/signatureNo").asString()).isEqualTo("QA-ACK-ONE");
        jdbc.update("UPDATE supply_shipment SET status='SHIPPED' WHERE id=36312");
        var missingRows = body(200, get(ORDERS + "/" + NEW_ORDER_NO, token));
        assertThat(missingRows.at("/logistics/legs/0/status").asString()).isEqualTo("EXCEPTION");
        assertThat(missingRows.at("/logistics/signatureNo").isNull()).isTrue();
        jdbc.update("UPDATE supply_shipment SET status='ACCEPTED' WHERE id=36312");
        assertThat(detail.at("/logistics/legs/0/statusName").asString()).isEqualTo("已签收");
        assertThat(detail.at("/payment/paymentStatus").asString()).isEqualTo("PAID");
        assertThat(detail.at("/order/paymentWarning").asString()).contains("缺少有效收款记录")
                .isEqualTo(newOrder.at("/items/0/paymentWarning").asString());
        assertThat(new BigDecimal(detail.at("/amounts/receivedAmount").asString())).isEqualByComparingTo("400.50");
        assertThat(detail.at("/invoice/businessType").asString()).isEqualTo("MERCHANT_ORDER");
        assertThat(detail.at("/invoice/status").asString()).isEqualTo("ISSUED");
        assertThat(detail.at("/invoice/invoiceType").asString()).isEqualTo("VAT_NORMAL");
        assertThat(detail.at("/invoice/documentType").asString()).isEqualTo("BLUE");
        assertThat(detail.at("/afterSales/0/status").asString()).isEqualTo("RETURNED");
        var completedNode = assertCurrentNode(detail, "已完成");
        assertThat(completedNode.get("occurredAt").asString()).isEqualTo("2026-12-15T04:00:00Z");
        assertThat(completedNode.get("summary").asString()).isEqualTo("完成签收");
        var shippedSteps = detail.at("/statusNodes/orderSteps").valueStream()
                .filter(node -> "待签收".equals(node.get("title").asString())).toList();
        assertThat(shippedSteps).singleElement().satisfies(step ->
                assertThat(step.get("status").asString()).isEqualTo("DONE"));
        assertThat(detail.at("/logs/1/title").asString()).isEqualTo("已完成");
        assertThat(detail.at("/logs/1/status").asString()).isEqualTo("DONE");
        assertThat(detail.at("/contractFile/url").isNull()).isTrue();
        assertThat(get(ORDERS + "/" + HISTORICAL_ORDER_NO + "?focusAfterSaleNo=QA-AS-ONE", token).statusCode()).isEqualTo(404);
        assertThat(get(ORDERS + "/MISSING", token).statusCode()).isEqualTo(404);
        assertThat(get(ORDERS + "?size=101", token).statusCode()).isEqualTo(400);
        var api = body(200, get("/v3/api-docs", null));
        assertThat(api.at("/components/schemas/AfterSaleView/properties/settlement/$ref").asString())
                .isEqualTo("#/components/schemas/AfterSaleSettlementResult");
        assertThat(api.at("/components/schemas/AfterSaleSettlementResult/properties").propertyNames())
                .containsExactlyInAnyOrder("status", "amount", "refundNo", "message");
        assertThat(api.at("/components/schemas/Result/properties").propertyNames()).containsExactly("created");
        var ruleRequest = api.at("/components/schemas/CashOrderRuleRequest");
        assertThat(ruleRequest.get("required").valueStream().map(JsonNode::asString))
                .contains("salesMinRateBps", "salesMaxRateBps").doesNotContain("discountRateBps");
        for (var schema : List.of(ruleRequest, api.at("/components/schemas/CashOrderRule"))) {
            assertThat(schema.get("properties").propertyNames())
                    .contains("salesMinRateBps", "salesMaxRateBps").doesNotContain("discountRateBps");
        }
        assertThat(api.get("paths").get(ORDERS).at("/get/responses/200/content/application~1json/schema/$ref").asString())
                .isEqualTo("#/components/schemas/OrderListPage");
        var detailOperation = api.get("paths").get(ORDERS + "/{orderNo}").get("get");
        assertThat(detailOperation.at("/responses/200/content/application~1json/schema/$ref").asString())
                .isEqualTo("#/components/schemas/OrderDetail");
        var orderNoParameters = detailOperation.get("parameters").valueStream()
                .filter(parameter -> "orderNo".equals(parameter.get("name").asString())).toList();
        assertThat(orderNoParameters).singleElement().satisfies(parameter ->
                assertOrderNumber(parameter.get("example"), NEW_ORDER_NO));
        assertOrderNumber(api.at("/components/schemas/OrderListRow/properties/orderNo/example"), NEW_ORDER_NO);
        assertOrderNumber(api.at("/components/schemas/OrderOverview/properties/orderNo/example"), NEW_ORDER_NO);

        for (String property : List.of("OrderListRow/properties/invoiceStatus", "OrderInvoice/properties/status")) {
            assertThat(api.at("/components/schemas/" + property + "/enum").valueStream().map(JsonNode::asString))
                    .containsExactly("NOT_APPLIED", "PENDING", "ISSUED");
        }
        assertInvoiceFacts(token);
        assertThat(api.get("paths").get(ORDERS).at("/get/parameters").toString()).contains("afterSalePendingReview");
        assertThat(api.get("paths").get(ORDERS + "/export").at("/get/parameters").toString())
                .contains("afterSalePendingReview");
        assertThat(api.at("/components/schemas/OrderPayment/properties/refunds").isMissingNode()).isFalse();

        // 核对无回执样本。未放行保持原型占位，订单结束后不再产生待签收提示。
        assertThat(body(200, get(ORDERS + "/DD36204", token)).at("/logistics/signStatus").asString()).isEqualTo("WAITING");
        for (var state : List.of("COMPLETED", "CLOSED", "CANCELLED")) {
            jdbc.update("UPDATE trade_order SET status=? WHERE order_no='DD36204'", state);
            var noReceipt = body(200, get(ORDERS + "/DD36204", token));
            assertThat(noReceipt.at("/logistics/signStatus").isNull()).as(state).isTrue();
            assertThat(noReceipt.at("/logistics/signedAt").isNull()).isTrue();
        }

        // 取消退出履约，已收款事实仍然有效。未收款即取消才计入已取消。
        jdbc.update("UPDATE trade_order SET status='CANCELLED' WHERE order_no IN (?, 'DD36204')", HISTORICAL_ORDER_NO);
        var canceledPaid = body(200, get(ORDERS + "/" + HISTORICAL_ORDER_NO, token));
        assertThat(canceledPaid.at("/order/orderStatus").isNull()).isTrue();
        assertThat(canceledPaid.at("/payment/paymentStatus").asString()).isEqualTo("PAID");
        var canceledUnpaid = body(200, get(ORDERS + "?paymentStatus=CANCELED", token));
        assertThat(canceledUnpaid.get("total").asLong()).isEqualTo(1);
        assertOrderNumber(canceledUnpaid.at("/items/0/orderNo"), "DD36204");
        assertThat(canceledUnpaid.at("/items/0/orderStatus").isNull()).isTrue();
        var canceledFile = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + ORDERS
                + "/export?paymentStatus=CANCELED")).header("Authorization", "Bearer " + token).GET().build();
        var canceledRows = client.send(canceledFile, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(canceledRows.statusCode()).isEqualTo(200);
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(canceledRows.body()))) {
            var sheet = workbook.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isOne();
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("DD36204");
            assertThat(sheet.getRow(1).getCell(8).getStringCellValue()).isEqualTo("—");
            assertThat(sheet.getRow(1).getCell(10).getStringCellValue()).isEqualTo("已取消");
        }

        // 仓配赠品行未绑定实购明细，不能根据已发数量或同主键的退货记录推断状态。
        jdbc.update("""
                INSERT INTO trade_order_gift (id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,delivered_qty)
                VALUES (36301,?,'QA-RULE','QA-GIFT','随单赠品巧粉袋',1,1)
                """, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id,shipment_id,order_item_id,sku_id,is_gift,shipped_qty)
                VALUES (36329,36312,NULL,36005,1,1)
                """);
        var withGift = body(200, get(ORDERS + "/" + NEW_ORDER_NO, token));
        assertThat(withGift.at("/items/0/itemStatus").asString()).isEqualTo("AFTER_SALE_COMPLETED");
        assertThat(withGift.at("/items/1/itemKind").asString()).isEqualTo("GIFT");
        assertThat(withGift.at("/items/1/itemStatus").isNull()).isTrue();
        assertThat(withGift.at("/logistics/signStatus").asString()).isEqualTo("PART_SIGNED");
        assertThat(withGift.at("/logistics/signedAt").isNull()).isTrue();

        // 同一秒建单，首批全部被支付条件排除，下一批仍应命中且不重复计数。
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,
                        payable_amount,status,created_at)
                WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n < 201)
                SELECT 37000+n, CONCAT('DD', 37000+n), 'PERSONAL','CASH','QA-BUYER',28.00,0,28.00,
                       'PENDING_PAY','2026-12-15 03:00:00' FROM seq
                """);
        jdbc.update("""
                INSERT INTO finance_payment_txn (id,txn_no,order_no,channel,amount,status,paid_at)
                VALUES (37999,'ZF37999','DD37001','WECHAT',28.00,'SUCCEEDED','2026-12-15 03:00:10')
                """);
        // 标记成功但渠道流水缺失或无效，列表、详情和覆盖多页的统计均不能计为已支付。
        for (String serial : new String[] {null, "WX 37999"}) {
            jdbc.update("UPDATE finance_payment_txn SET channel_txn_no=? WHERE id=37999", serial);
            assertThat(body(200, get(ORDERS + "?keyword=DD37&paymentStatus=PAID", token)).get("total").asLong()).isZero();
            assertThat(body(200, get(ORDERS + "/DD37001", token)).at("/order/paymentStatus").asString()).isEqualTo("UNPAID");
        }
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX-37999' WHERE id=37999");
        var finalBatch = body(200, get(ORDERS + "?keyword=DD37&paymentStatus=PAID", token));
        assertThat(finalBatch.get("total").asLong()).isEqualTo(1);
        assertThat(finalBatch.at("/items/0/paymentWarning").asString()).contains("缺少有效收款记录");
        assertOrderNumber(finalBatch.at("/items/0/orderNo"), "DD37001");
        var lastPage = body(200, get(ORDERS + "?keyword=DD37&page=201&size=1", token));
        assertThat(lastPage.get("total").asLong()).isEqualTo(201);
        assertThat(lastPage.at("/stats/pendingPaymentOrderCount").asLong()).isEqualTo(200);
        assertThat(lastPage.at("/stats/releasedCashOrderCount").asLong()).isEqualTo(1);
        assertOrderNumber(lastPage.at("/items/0/orderNo"), "DD37001");

        assertAfterSaleQueue(token);
        // 业务编号不匹配时，不能读取其他用户、俱乐部、收货人或应收单的信息。
        jdbc.update("UPDATE trade_order SET user_no='UNKNOWN-USER',club_code='UNKNOWN-CLUB' WHERE order_no=?", NEW_ORDER_NO);
        jdbc.update("UPDATE trade_order_address_snapshot SET order_no='DD99999991' WHERE order_no=?", NEW_ORDER_NO);
        jdbc.update("UPDATE finance_receivable SET order_no='DD99999991' WHERE order_no=?", NEW_ORDER_NO);
        var unmatched = body(200, get(ORDERS + "/" + NEW_ORDER_NO, token));
        assertThat(unmatched.at("/buyerAndShipping/buyerName").isNull()).isTrue();
        assertThat(unmatched.at("/buyerAndShipping/clubName").isNull()).isTrue();
        assertThat(unmatched.at("/buyerAndShipping/receiverPhone").isNull()).isTrue();
        assertThat(unmatched.toString()).doesNotContain("AR36222");

        assertThat(output.getOut()).contains("operation=订单列表", "operation=订单详情", "orderNo=" + NEW_ORDER_NO)
                .doesNotContain("13800000000", "街道测试门牌", token);
    }

    private void assertAfterSaleQueue(String token) throws Exception {
        var reader = new Actor(new Access(8L, "qa", "仅订单", 1, false, List.of(), Set.of(), Set.of(),
                Map.of("orders", Scope.ALL)), "127.0.0.1");
        var restricted = new OrderListCriteria(null, null, null, null, null, null, null, true, 1, 10);
        assertThatThrownBy(() -> queries.list(reader, restricted)).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        // 第一批游标内没有命中。第二批的一笔订单挂两张待审申请，跨行不能多计。
        jdbc.update("""
                INSERT INTO aftersale_request (id,aftersale_no,order_no,user_no,aftersale_type,status,reason_code)
                VALUES (38101,'QA-QUEUE-1','DD37001','QA-BUYER','RETURN_REFUND','PENDING_REVIEW','QA'),
                       (38102,'QA-QUEUE-2','DD37001','QA-BUYER','EXCHANGE','PENDING_REVIEW','QA'),
                       (38103,'QA-QUEUE-3','DD37002','QA-BUYER','RETURN_REFUND','INSPECTING','QA')
                """);
        jdbc.update("""
                INSERT INTO aftersale_request_item (id,aftersale_no,order_item_id,shipment_no,sku_code,applied_qty)
                VALUES (38104,'QA-QUEUE-1',38201,'QA-SHIP-A','QA-1',1),
                       (38105,'QA-QUEUE-1',38202,'QA-SHIP-B','QA-2',1),
                       (38106,'QA-QUEUE-2',38203,'QA-SHIP-C','QA-3',1),
                       (38107,'QA-QUEUE-3',38204,'QA-SHIP-D','QA-4',1)
                """);
        var query = "?keyword=DD37&afterSalePendingReview=true";
        var filtered = body(200, get(ORDERS + query + "&size=1", token));
        assertThat(filtered.get("total").asLong()).isEqualTo(1);
        assertThat(filtered.at("/stats/pendingReviewCount").asLong()).isEqualTo(2);
        assertThat(filtered.at("/stats/pendingReviewOrderCount").asLong()).isOne();
        assertThat(filtered.at("/items/0/pendingReviewCount").asInt()).isEqualTo(2);
        assertThat(filtered.at("/items/0/orderNo").asString()).isEqualTo("DD37001");
        assertThat(body(200, get(ORDERS + query + "&paymentStatus=UNPAID", token)).get("total").asLong()).isZero();
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + ORDERS + "/export" + query))
                .header("Authorization", "Bearer " + token).GET().build();
        var file = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(file.statusCode()).isEqualTo(200);
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(file.body()))) {
            var sheet = book.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isOne();
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("DD37001");
            assertThat(sheet.getRow(1).getCell(10).getStringCellValue()).isEqualTo("已支付");
        }
        jdbc.update("""
                INSERT INTO finance_refund_txn
                    (id,refund_no,payment_txn_no,order_no,aftersale_no,channel,refund_amount,status,refunded_at,created_at,channel_refund_no)
                VALUES (38108,'TK38108','ZF37999','DD37001','QA-QUEUE-1','WECHAT',8,'SUCCEEDED',
                        '2026-12-17 11:00:00','2026-12-17 10:00:00','WX-REF-38108'),
                       (38109,'TK38109','ZF37999','DD37001','QA-QUEUE-3','WECHAT',5,'FAILED',
                        NULL,'2026-12-17 10:00:00',NULL)
                """);
        var detail = body(200, get(ORDERS + "/DD37001", token));
        var payment = detail.get("payment");
        assertThat(detail.at("/order/paymentStatus").asString()).isEqualTo("PAID");
        assertThat(detail.at("/order/paymentWarning").asString()).contains("已部分退款", "退款渠道异常")
                .doesNotContain("退款处理中");
        assertThat(payment.get("refundStatus").asString()).isEqualTo("FAILED");
        assertThat(payment.get("refundNo").asString()).isEqualTo("TK38109");
        assertThat(payment.get("refunds").size()).isEqualTo(2);
        assertThat(payment.at("/refunds/0/afterSaleNo").isNull()).isTrue();
        assertThat(payment.at("/refunds/1/afterSaleNo").asString()).isEqualTo("QA-QUEUE-1");
        assertThat(payment.at("/refunds/1/status").asString()).isEqualTo("SUCCESS");
        assertThat(payment.at("/refunds/1/refundedAt").asString()).isEqualTo("2026-12-17T11:00:00Z");
        var readOnly = queries.detail(reader, "DD37001", null).payment();
        assertThat(readOnly.refunds()).hasSize(2);
        assertThat(readOnly.refunds().getLast().afterSaleNo()).isEqualTo("QA-QUEUE-1");
        assertThat(readOnly.refundedAmount()).isEqualByComparingTo("8");
        assertThat(readOnly.refundingAmount()).isZero();
        assertThat(readOnly.netReceivedAmount()).isEqualByComparingTo("20");
        var visible = queries.list(reader, new OrderListCriteria("DD37001", null, null, null, null,
                null, null, false, 1, 10));
        assertThat(visible.stats().pendingReviewCount()).isNull();
        assertThat(visible.items().getFirst().pendingReviewCount()).isNull();
        jdbc.update("""
                INSERT INTO finance_refund_txn
                    (id, refund_no, payment_txn_no, order_no, channel, refund_amount, status)
                VALUES (38110, 'TK38110', 'ZF37999', 'DD37001', 'WECHAT', 20, 'PENDING')
                """);
        var warning = body(200, get(ORDERS + query, token)).at("/items/0/paymentWarning").asString();
        assertThat(warning).contains("已部分退款", "退款处理中", "退款渠道异常");
        var inFlight = queries.detail(reader, "DD37001", null).payment();
        assertThat(inFlight.refundedAmount()).isEqualByComparingTo("8");
        assertThat(inFlight.refundingAmount()).isEqualByComparingTo("20");
        assertThat(inFlight.netReceivedAmount()).isEqualByComparingTo("20");
        assertThat(body(200, get(ORDERS + "/DD37001", token)).at("/order/paymentWarning").asString())
                .isEqualTo(warning);
        jdbc.update("UPDATE finance_refund_txn SET status='SUCCEEDED' WHERE id=38110");
        var refunded = body(200, get(ORDERS + query, token)).at("/items/0");
        assertThat(refunded.get("paymentStatus").asString()).isEqualTo("PAID");
        assertThat(refunded.get("paymentWarning").asString()).contains("已部分退款", "退款渠道异常").doesNotContain("已全额退款", "退款处理中");
        // 留下新一笔退款成功但缺回执的场景，历史失败退款已排除也不能误判为正常。
        jdbc.update("UPDATE finance_refund_txn SET deleted=1 WHERE id=38109");
        var missing = body(200, get(ORDERS + "/DD37001", token)).at("/order/paymentWarning").asString();
        assertThat(body(200, get(ORDERS + "/DD37001", token)).at("/payment/refunds/0/status").isNull()).isTrue();
        assertThat(queries.detail(reader, "DD37001", null).payment().netReceivedAmount()).isNull();
        assertThat(missing).contains("退款渠道异常", "已部分退款").doesNotContain("已全额退款");
        jdbc.update("UPDATE finance_refund_txn SET channel_refund_no='WX-REF-38110',"
                + "refunded_at=UTC_TIMESTAMP(6) + INTERVAL 1 DAY WHERE id=38110");
        assertThat(body(200, get(ORDERS + query, token)).at("/items/0/paymentWarning").asString())
                .contains("退款渠道异常", "已部分退款").doesNotContain("已全额退款");
        jdbc.update("""
                UPDATE finance_refund_txn SET channel_refund_no=CONCAT('WX-REF-', id),
                    refunded_at='2026-12-17 11:01:00' WHERE id IN (38108,38110)
                """);
        var reconciled = body(200, get(ORDERS + "/DD37001", token)).at("/order/paymentWarning").asString();
        var completed = queries.detail(reader, "DD37001", null).payment();
        assertThat(completed.refundedAmount()).isEqualByComparingTo("28");
        assertThat(completed.netReceivedAmount()).isZero();
        assertThat(reconciled).contains("已全额退款").doesNotContain("退款渠道异常");
    }

    private void assertInvoiceFacts(String token) throws Exception {
        // 新的专票申请不能覆盖原有效普票的票种和申请时间。
        jdbc.update("""
                INSERT INTO finance_invoice_request (id,request_no,user_no,club_code,invoice_type,title,total_amount,status,created_at)
                VALUES (36401,'KP36401','QA-BUYER','QA-CLUB','VAT_SPECIAL','联调俱乐部专票',400.50,
                        'NEED_SUPPLEMENT','2026-12-15 05:15:00')
                """);
        jdbc.update("""
                INSERT INTO finance_invoice_order (id,request_no,order_no,applied_amount)
                VALUES (36402,'KP36401',?,400.50)
                """, NEW_ORDER_NO);
        var issued = invoiceForOrder(token, "ISSUED");
        assertThat(issued.get("appliedAt").asString()).isEqualTo("2026-12-15T04:20:00Z");
        assertThat(issued.get("issuedAt").asString()).isEqualTo("2026-12-15T05:00:00Z");
        assertThat(issued.get("invoiceType").asString()).isEqualTo("VAT_NORMAL");

        // 已开票但未登记票面日期，仍优先于更新的待补申请，时间线不借用申请时间。
        jdbc.update("UPDATE finance_invoice_document SET issued_at=NULL WHERE invoice_no='FP36323'");
        assertThat(invoiceForOrder(token, "ISSUED").get("issuedAt").isNull()).isTrue();
        var service = body(200, get(ORDERS + "/" + NEW_ORDER_NO, token)).at("/statusNodes/serviceSteps/0");
        assertThat(service.get("title").asString()).isEqualTo("已开票");
        assertThat(service.get("occurredAt").isNull()).isTrue();

        // 已经开具了红票，即便原蓝票状态还未回写，也只能展示剩余待补资料的申请。
        jdbc.update("""
                INSERT INTO finance_invoice_document
                    (id,request_no,invoice_no,doc_type,red_for_invoice_no,amount,status,issued_at)
                VALUES (36403,'KP36321','FP36403','RED','FP36323',-400.50,'ISSUED','2026-12-15 05:30:00')
                """);
        var pending = invoiceForOrder(token, "PENDING");
        assertThat(pending.get("invoiceType").asString()).isEqualTo("VAT_SPECIAL");
        assertThat(pending.get("appliedAt").asString()).isEqualTo("2026-12-15T05:15:00Z");
        assertThat(pending.get("issuedAt").isNull()).isTrue();
        assertThat(pending.get("documentType").isNull()).isTrue();

        jdbc.update("UPDATE finance_invoice_document SET status='RED_REVERSED' WHERE invoice_no='FP36323'");
        jdbc.update("UPDATE finance_invoice_document SET deleted=1 WHERE invoice_no='FP36403'");
        jdbc.update("UPDATE finance_invoice_request SET status='PENDING' WHERE request_no='KP36401'");
        invoiceForOrder(token, "PENDING");
        for (String status : List.of("REJECTED", "CANCELLED", "ISSUED")) {
            // 只有申请标成已开票、没有有效蓝票，同样不能推断已开票。
            jdbc.update("UPDATE finance_invoice_request SET status=? WHERE request_no='KP36401'", status);
            var empty = invoiceForOrder(token, "NOT_APPLIED");
            assertThat(empty.get("invoiceType").isNull()).isTrue();
            assertThat(empty.get("appliedAt").isNull()).isTrue();
            assertThat(empty.get("issuedAt").isNull()).isTrue();
        }
    }

    private JsonNode invoiceForOrder(String token, String expected) throws Exception {
        var list = body(200, get(ORDERS + "?keyword=" + NEW_ORDER_NO, token));
        var invoice = body(200, get(ORDERS + "/" + NEW_ORDER_NO, token)).get("invoice");
        assertThat(list.at("/items/0/invoiceStatus")).isEqualTo(invoice.get("status"));
        assertThat(invoice.get("status").asString()).isEqualTo(expected);
        return invoice;
    }

    private static void assertOrderNumber(JsonNode number, String expected) {
        assertThat(number.isString()).isTrue();
        assertThat(number.asString()).isEqualTo(expected);
    }

    private static JsonNode assertCurrentNode(JsonNode detail, String title) {
        var steps = detail.at("/statusNodes/orderSteps");
        var matches = steps.valueStream().filter(node -> title.equals(node.get("title").asString())).toList();
        assertThat(matches).hasSize(1);
        assertThat(steps.valueStream().filter(node -> "CURRENT".equals(node.get("status").asString())).toList())
                .containsExactly(matches.getFirst());
        return matches.getFirst();
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode body(int status, HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(status);
        return json.readTree(response.body());
    }

    private void seed() {
        jdbc.update("INSERT INTO identity_user (id,user_no,display_name) VALUES (36101,'QA-BUYER','联调买家')");
        jdbc.update("INSERT INTO customer_club (id,club_code,name) VALUES (36102,'QA-CLUB','联调俱乐部')");
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,discount_amount,
                    payable_amount,status,created_at,paid_at,cancelled_at,completed_at)
                VALUES
                    (36201,?,'PERSONAL','CASH','QA-BUYER',NULL,130.00,0,130.00,'CLOSED',
                     '2026-12-14 15:59:59',NULL,'2026-12-14 16:03:00',NULL),
                    (36202,'DD36202','CLUB','CREDIT','QA-BUYER','QA-CLUB',380.70,0,380.70,'TO_SHIP',
                     '2026-12-14 16:00:00','2026-12-14 16:02:00',NULL,NULL),
                    (126160017817604097,?,'CLUB','CREDIT','QA-BUYER','QA-CLUB',450.50,50.00,400.50,'COMPLETED',
                     '2026-12-15 01:00:00','2026-12-15 01:03:00',NULL,'2026-12-15 04:00:00'),
                    (36204,'DD36204','PERSONAL','CASH','QA-BUYER',NULL,50.00,0,50.00,'PENDING_PAY',
                     '2026-12-14 15:57:00',NULL,NULL,NULL)
                """, HISTORICAL_ORDER_NO, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO finance_receivable (id,receivable_no,order_no,club_code,receivable_amount,received_amount,due_date,status)
                VALUES (36221,'AR36221','DD36202','QA-CLUB',380.70,0,'2026-12-31','OPEN'),
                       (36222,'AR36222',?,'QA-CLUB',400.50,400.50,'2026-12-31','PAID')
                """, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO finance_payment_txn (id,txn_no,order_no,channel,amount,status,paid_at)
                VALUES (36220,'ZF36220',?,'WECHAT',130.00,'SUCCEEDED','2026-12-14 16:00:00')
                """, HISTORICAL_ORDER_NO);
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX-36220' WHERE id=36220");
        // 即使其他业务单号恰好相同，续约退款也不属于商城订单。
        jdbc.update("""
                INSERT INTO finance_payment_txn (id,txn_no,biz_type,order_no,channel,amount,status)
                VALUES (36223,'QA-HAWK-PAY','HAWK_RENEWAL','DD36204','WECHAT',200,'SUCCEEDED')
                """);
        jdbc.update("""
                INSERT INTO finance_refund_txn (id,refund_no,payment_txn_no,order_no,channel,refund_amount)
                VALUES (36224,'QA-HAWK-RETURN','QA-HAWK-PAY','DD36204','WECHAT',200)
                """);
        jdbc.update("""
                INSERT INTO trade_order_address_snapshot
                    (id,order_no,receiver_name,receiver_phone,province_code,city_code,district_code,detail_address)
                VALUES (36231,?,'联调收货人','13800000000','440000','440100','440106','街道测试门牌')
                """, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,sku_spec_snapshot,
                    ordered_qty,shipped_qty,accepted_qty,unit_price,line_payable_amount)
                VALUES (36301,?,'SAL36001','QA-SPU-ONE','QA-SKU-ONE','成交台球巧粉','绿色',3,3,3,150.00,400.50),
                       (36302,'DD36202','SAL36002','QA-SPU-TWO','QA-SKU-TWO','成交杆头','蓝色',3,0,0,126.90,380.70)
                """, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO supply_warehouse (id,warehouse_code,name,iam_unit_id,status)
                VALUES (36310,'QA-WH-ONE','联调发货仓',36310,'ENABLED')
                """);
        jdbc.update("""
                INSERT INTO supply_fulfillment_task (id,task_no,order_no,warehouse_id,status)
                VALUES (36311,'QA-TASK-ONE',?,36310,'SHIPPED')
                """, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO supply_shipment (id,shipment_no,task_id,order_no,warehouse_id,delivery_mode,status,shipped_at)
                VALUES (36312,'QA-SHIP-ONE',36311,?,36310,'EXPRESS','ACCEPTED','2026-12-15 03:00:00')
                """, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id,shipment_id,order_item_id,sku_id,shipped_qty)
                VALUES (36313,36312,36301,36001,3)
                """);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance (id,order_no,shipment_no,acceptance_no,accept_mode,accepted_at)
                VALUES (36314,?,'QA-SHIP-ONE','QA-ACK-ONE','BUYER_CONFIRM','2026-12-15 04:00:00')
                """, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO trade_order_status_log (id,order_no,from_status,to_status,operator_type,occurred_at,remark)
                VALUES (36315,?,'SHIPPED','COMPLETED','SYSTEM','2026-12-15 04:00:00','完成签收'),
                       (36325,?,'TO_SHIP','SHIPPED','SYSTEM','2026-12-15 03:00:00','已出库'),
                       (36326,'DD36204',NULL,'PENDING_PAY','CUSTOMER','2026-12-14 15:57:00','创建待付款订单'),
                       (36327,'DD36204','PENDING_PAY','PENDING_PAY','SYSTEM','2026-12-14 15:58:00','再次等待付款')
                """, NEW_ORDER_NO, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO aftersale_request (id,aftersale_no,order_no,user_no,club_code,aftersale_type,status,reason_code)
                VALUES (36316,'QA-AS-ONE',?,'QA-BUYER','QA-CLUB','RETURN_REFUND','COMPLETED','QA')
                """, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO aftersale_request_item (id,aftersale_no,order_item_id,shipment_no,sku_code,applied_qty)
                VALUES (36317,'QA-AS-ONE',36301,'QA-SHIP-ONE','QA-SKU-ONE',1)
                """);
        jdbc.update("""
                INSERT INTO finance_invoice_request (id,request_no,user_no,club_code,invoice_type,title,total_amount,status,created_at)
                VALUES (36321,'KP36321','QA-BUYER','QA-CLUB','VAT_NORMAL','联调发票',400.50,'ISSUED','2026-12-15 04:20:00')
                """);
        jdbc.update("""
                INSERT INTO finance_invoice_order (id,request_no,order_no,applied_amount)
                VALUES (36322,'KP36321',?,400.50)
                """, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO finance_invoice_document (id,request_no,invoice_no,amount,status,issued_at)
                VALUES (36323,'KP36321','FP36323',400.50,'ISSUED','2026-12-15 05:00:00')
                """);
        jdbc.update("""
                INSERT INTO finance_invoice_document_order (id,invoice_no,order_no,allocated_amount)
                VALUES (36324,'FP36323',?,400.50)
                """, NEW_ORDER_NO);
        jdbc.update("""
                INSERT INTO contract_template_version (id,template_code,version_no,title,content_html,status,activated_at)
                VALUES (36330,'QA-READ-TPL',1,'联调账期合同','<p>联调合同</p>','ACTIVE','2026-12-14 01:00:00')
                """);
        jdbc.update("""
                INSERT INTO contract_order_agreement (id,contract_no,order_no,club_code,template_code,template_version_no,contract_amount,
                    credit_days,status,signed_at,signed_pdf)
                VALUES (36331,'HT126160017817604097',?,'QA-CLUB','QA-READ-TPL',1,400.50,30,'SIGNED',
                        '2026-12-15 02:00:00',JSON_OBJECT('file_key','mall/private/contracts/qa.pdf','url',''))
                """, NEW_ORDER_NO);
    }
}
