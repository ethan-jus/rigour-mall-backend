package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.supply.api.OrderFulfillment.Create;
import com.rigour.mall.supply.api.OrderFulfillment.Line;
import com.rigour.mall.supply.api.OrderFulfillment.Stage;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderAcceptances;
import com.rigour.mall.trade.api.TradeOrderAcceptances.Acceptance;
import com.rigour.mall.trade.api.TradeOrderAcceptances.AcceptedLine;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CashPaymentSettlement;
import com.rigour.mall.usecase.finance.returns.ReturnSettlement;
import com.rigour.mall.usecase.finance.returns.SalesReturns;
import com.rigour.mall.usecase.trade.MiniMemberOrders;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** 模拟微信支付和渠道回执，实际执行小程序取消、仓储预占及出库、订单和财务事务。 */
@TestPropertySource(properties = "mall.finance.refund.cancellation.enabled=true")
class PaidOrderCancellationWorkflowTest extends AdminHttpTestSupport {
    private static final long BUYER = 96101;
    @Autowired MiniMemberOrders orders;
    @Autowired TradeOrderReads reads;
    @Autowired StringRedisTemplate tokens;
    @Autowired TradeOrderAdministration administration;
    @Autowired TradeOrderAcceptances signatures;
    @Autowired CashPaymentSettlement payments;
    @Autowired SalesReturns refunds;
    @Autowired OrderReturns returns;
    @Autowired OrderFulfillment supply;
    @Autowired TransactionTemplate transactions;
    private final Browser admin = new Browser();

    @BeforeEach
    void prepare() throws Exception {
        admin.login("developer", BOOTSTRAP, 200);
        jdbc.update("""
                INSERT IGNORE INTO identity_user (id,user_no,display_name) VALUES
                    (96101,'BUYER96101','下单会员'),(96102,'BUYER96102','其他会员')
                """);
    }

    @Test
    void cancelsOnceAndRefundsDiscountedGoodsWithPaidFreightAfterConfirmedFailure() throws Exception {
        var original = seed(96201, null);
        assertThat(supply.getFulfillmentProgress(original).stage()).isEqualTo(Stage.NOT_STARTED);
        var before = orders.detail(BUYER, original);
        assertThat(before.canCancel()).isTrue();
        assertThat(before.refundStatus()).isNull();
        assertThat(before.refundingAmount()).isNull();
        assertThat(before.refundedAmount()).isNull();
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX-UNKNOWN' WHERE order_no=?", original);
        assertThat(orders.detail(BUYER, original).canCancel()).isFalse();
        assertThatThrownBy(() -> orders.act(BUYER, original, 1, "mismatch", true)).isInstanceOf(BizException.class);
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX96201' WHERE order_no=?", original);
        assertThatThrownBy(() -> orders.act(96102, original, 1, "foreign", true)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> orders.act(BUYER, original, 2, "stale", true)).isInstanceOf(BizException.class);
        assertThat(returns.entries(original)).isEmpty();
        try (var pool = Executors.newFixedThreadPool(2)) {
            Runnable cancel = () -> orders.act(BUYER, original, 1, "cancel-once", true);
            var first = pool.submit(cancel);
            var replay = pool.submit(cancel);
            first.get(15, TimeUnit.SECONDS);
            replay.get(15, TimeUnit.SECONDS);
        }
        assertThatThrownBy(() -> orders.act(BUYER, original, 1, "another-key", true)).isInstanceOf(BizException.class);
        var attempt = cancelled(original);
        var stopped = orders.detail(BUYER, original).order();
        assertThat(stopped.closed()).isTrue();
        assertThat(stopped.closedAt()).isNotNull();
        assertThat(stopped.paidAt()).isNotNull();
        assertThat(stopped.closeReason()).isEqualTo("订单已取消");
        assertThat(stopped.paymentStatus().name()).isEqualTo("PAID");
        assertThat(mini(BUYER, route(original, "PS999", orders.detail(BUYER, original).order().version()),
                received(96201, 2), "cancelled-sign").statusCode()).isEqualTo(409);
        refunds.processing(attempt, receiptTime(attempt, 1));
        // 隔离故障注入。原支付暂不可见时不能误报无需退款，也不可泄漏未核实的退款明细。
        jdbc.update("UPDATE finance_payment_txn SET deleted=1 WHERE order_no=?", original);
        var unresolved = admin.read("trade/orders/" + original);
        assertThat(unresolved.at("/order/paymentWarning").asString()).contains("退款渠道异常");
        assertThat(unresolved.at("/payment/refundStatus").asString()).isEqualTo("PROCESSING");
        assertThat(unresolved.at("/payment/refundNo").isNull()).isTrue();
        assertThat(unresolved.at("/payment/refunds").size()).isZero();
        assertThat(unresolved.at("/payment/refundedAmount").isNull()).isTrue();
        assertThat(unresolved.at("/payment/netReceivedAmount").isNull()).isTrue();
        jdbc.update("UPDATE finance_payment_txn SET deleted=0 WHERE order_no=?", original);
        assertThatThrownBy(() -> refunds.retry(attempt)).isInstanceOf(BizException.class);
        var failedAt = receiptTime(attempt, 2);
        refunds.fail(attempt, "NOT_SENT", failedAt);
        refunds.fail(attempt, "NOT_SENT", failedAt);
        assertProgress(original, "FAILED", 0, 0);
        assertThat(admin.read("trade/orders/" + original).at("/order/paymentWarning").asString())
                .contains("退款渠道异常").doesNotContain("支付渠道流水异常", "已全额退款");
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX-MISMATCH' WHERE order_no=?", original);
        assertThat(admin.read("trade/orders/" + original).at("/order/paymentWarning").asString()).contains("支付渠道流水异常");
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX96201' WHERE order_no=?", original);
        var next = refunds.retry(attempt);
        assertThat(refunds.retry(attempt)).isEqualTo(next);
        assertThat(next.refundNo()).isEqualTo(attempt.refundNo());
        assertThat(next.attemptNo()).isEqualTo(2);
        assertThatThrownBy(() -> refunds.confirm(attempt, "WX-OLD", now())).isInstanceOf(BizException.class);
        assertProgress(original, "PENDING", 89, 0);
        var paidAt = receiptTime(next.attempt(), 1);
        refunds.confirm(next.attempt(), "WX-CANCEL-96201", paidAt);
        refunds.confirm(next.attempt(), "WX-CANCEL-96201", paidAt);
        assertThatThrownBy(() -> refunds.fail(next.attempt(), "NOT_SENT", now())).isInstanceOf(BizException.class);
        assertProgress(original, "REFUNDED", 0, 89);
        var full = admin.read("trade/orders/" + original).get("payment");
        assertThat(full.get("refundedAmount").asInt()).isEqualTo(89);
        assertThat(full.get("netReceivedAmount").isNumber()).isTrue();
        assertThat(full.get("netReceivedAmount").asInt()).isZero();
        assertThat(full.at("/refunds/0/afterSaleNo").isNull()).isTrue();
        assertThat(admin.read("trade/orders/" + original).get("items").valueStream()
                .allMatch(row -> row.get("returnedQty").isNull())).isTrue();
        assertThat(admin.read("trade/orders/" + original).at("/order/paymentWarning").asString())
                .contains("已全额退款").doesNotContain("支付渠道流水异常", "退款渠道异常");
        assertThat(returns.entries(original)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn WHERE order_no=?", Long.class, original)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_return_line WHERE order_no=?", Long.class, original)).isZero();
    }

    @Test
    void stopsWaitingAndReadyWarehousesBeforeRefundAndReleasesReservations() throws Exception {
        for (int available : List.of(1, 2)) {
            var task = warehouseTask(96210 + available, available);
            var no = task.no();
            assertThat(orders.detail(BUYER, no).canCancel()).isTrue();
            var initial = supply.getFulfillmentProgress(no);
            assertThat(initial.stage()).isEqualTo(available == 1 ? Stage.WAITING_STOCK : Stage.READY_TO_SHIP);
            // 外层业务回滚时不能只退库存或留下退款任务，原请求键仍可重新提交。
            transactions.executeWithoutResult(tx -> {
                orders.act(BUYER, no, 1, "cancel-" + no, true);
                assertThat(supply.getFulfillmentProgress(no).stage()).isEqualTo(Stage.CANCELLED);
                cancelled(no);
                tx.setRollbackOnly();
            });
            assertThat(supply.getFulfillmentProgress(no)).isEqualTo(initial);
            assertThat(returns.entries(no)).isEmpty();
            orders.act(BUYER, no, 1, "cancel-" + no, true);
            assertThat(supply.getFulfillmentProgress(no).stage()).isEqualTo(Stage.CANCELLED);
            var balance = admin.read(task.path() + "/inventory").at("/balances/0");
            assertThat(balance.get("reservedQty").asInt()).isZero();
            assertThat(balance.get("availableQty").asInt()).isEqualTo(available);
            var attempt = cancelled(no);
            refunds.confirm(attempt, "WX-CANCEL-" + no, receiptTime(attempt, 1));
            assertProgress(no, "REFUNDED", 0, 89);
        }
    }

    @Test
    void actualShipmentAndCancellationNeverBothSucceed() throws Exception {
        var sent = warehouseTask(96221, 2);
        assertThat(ship(sent)).isEqualTo(201);
        var current = jdbc.queryForObject("SELECT version FROM trade_order WHERE order_no=?", Long.class, sent.no());
        assertThatThrownBy(() -> orders.act(BUYER, sent.no(), current, "shipped-cancel", true)).isInstanceOf(BizException.class);
        assertShipped(sent.no());

        var task = warehouseTask(96222, 2);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var shipment = pool.submit(() -> {
                start.await();
                return ship(task);
            });
            var cancellation = pool.submit(() -> {
                start.await();
                try {
                    orders.act(BUYER, task.no(), 1, "cancel-race", true);
                    return true;
                } catch (BizException conflict) {
                    return false;
                }
            });
            start.countDown();
            boolean stopped = cancellation.get(15, TimeUnit.SECONDS);
            assertThat(shipment.get(15, TimeUnit.SECONDS)).isEqualTo(stopped ? 409 : 201);
            if (stopped) {
                assertThat(supply.getFulfillmentProgress(task.no()).stage()).isEqualTo(Stage.CANCELLED);
                cancelled(task.no());
            } else {
                assertShipped(task.no());
            }
        }
    }

    @Test
    void onlyOwnerCanConfirmAllActualGoodsWithAReplayableResult() throws Exception {
        var task = warehouseTask(96241, 2);
        var shipment = shipBatch(task.path(), task.taskNo());
        var detail = orders.detail(BUYER, task.no());
        var batch = detail.logistics().getFirst();
        assertThat(batch.canAccept()).isTrue();
        assertThat(batch.lines().getFirst().itemId()).isEqualTo("96241");
        assertThat(batch.lines().getFirst().shippedQty()).isEqualTo(2);
        var logistics = mini(BUYER, "trade/orders/" + task.no() + "/logistics", null, "");
        assertThat(json.readTree(logistics.body()).at("/0/canAccept").asBoolean()).isTrue();
        var url = route(task.no(), shipment, detail.order().version());
        var body = received(96241, 2);
        assertThat(mini(96102, url, body, "other").statusCode()).isEqualTo(404);
        assertThat(mini(BUYER, route(task.no(), shipment, detail.order().version() + 1), body, "stale").statusCode()).isEqualTo(409);
        assertThat(mini(BUYER, route(task.no(), "PS999", detail.order().version()), body, "foreign").statusCode()).isEqualTo(409);
        for (var value : List.of(0, 1, 3, -1, 1.5, "2")) {
            assertThat(mini(BUYER, url, received(96241, value), "bad").statusCode()).as("实签 %s", value).isEqualTo(400);
        }
        assertThat(mini(BUYER, url, received(96242, 2), "other-line").statusCode()).isEqualTo(400);
        var forged = mini(BUYER, url, Map.of("lines", body.get("lines"), "acceptanceNo", "QS999"), "forge");
        assertThat(forged.statusCode()).isEqualTo(400);
        assertThat(json.readTree(forged.body()).path("reasonCode").asString()).isEqualTo("71000225");
        assertThat(json.readTree(forged.body()).at("/errors/0/field").asString()).isEqualTo("acceptanceNo");
        var rejected = mini(BUYER, url, Map.of("lines", List.of(Map.of("itemId", "96241", "itemKind", "SALE",
                "acceptedQty", 2, "rejectedQty", 1))), "reject");
        assertThat(rejected.statusCode()).isEqualTo(400);
        assertThat(json.readTree(rejected.body()).path("reasonCode").asString()).isEqualTo("71000224");
        assertThat(json.readTree(rejected.body()).at("/errors/0/field").asString()).isEqualTo("rejectedQty");
        assertThat(orders.detail(BUYER, task.no()).logistics().getFirst().canAccept()).isTrue();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> mini(BUYER, url, body, "buyer-accept"));
            var replay = pool.submit(() -> mini(BUYER, url, body, "buyer-accept"));
            for (var result : List.of(first, replay)) {
                var response = result.get(15, TimeUnit.SECONDS);
                assertThat(response.statusCode()).as(response.body()).isEqualTo(204);
            }
        }
        assertThat(mini(BUYER, url, received(96241, 1), "buyer-accept").statusCode()).isEqualTo(409);
        var done = orders.detail(BUYER, task.no());
        assertThat(done.logistics().getFirst().canAccept()).isFalse();
        assertThat(done.logistics().getFirst().acceptedAt()).isNotNull();
        assertThat(done.items().getFirst().acceptedQty()).isEqualTo(2);
        assertThat(done.order().orderStatus().name()).isEqualTo("COMPLETED");
        assertThat(mini(BUYER, route(task.no(), shipment, done.order().version()), body, "new").statusCode()).isEqualTo(409);
        assertThat(jdbc.queryForList("""
                SELECT acceptance_no FROM trade_delivery_acceptance
                WHERE order_no=? AND accept_mode='BUYER_CONFIRM' AND confirmer_id=?
                """, String.class, task.no(), BUYER)).singleElement().asString().matches("QS[1-9][0-9]+");
    }

    @Test
    void staffDiscrepancyCannotBeOverwrittenAndDifferentRequestKeysCannotDoubleSign() throws Exception {
        var staff = warehouseTask(96242, 2);
        var batch = shipBatch(staff.path(), staff.taskNo());
        transactions.executeWithoutResult(tx -> {
            administration.lockOrder(staff.no());
            var receipt = new Acceptance(staff.no(), batch, "QS96242", TradeOrderAcceptances.Mode.STAFF_PROOF,
                    10001L, Instant.now(), List.of("test/receipt.jpg"), List.of(new AcceptedLine("SALE", 96242, 1, 1)));
            assertThat(signatures.recordAcceptance(receipt)).isTrue();
        });
        var after = orders.detail(BUYER, staff.no());
        assertThat(after.logistics().getFirst().canAccept()).isFalse();
        assertThat(after.logistics().getFirst().acceptedAt()).isNull();
        assertThat(mini(BUYER, route(staff.no(), batch, after.order().version()), received(96242, 2),
                "overwrite-staff").statusCode()).isEqualTo(409);
        assertShipped(staff.no());
        assertThat(orders.detail(BUYER, staff.no()).items().getFirst().acceptedQty()).isOne();

        var task = warehouseTask(96243, 2);
        var shipment = shipBatch(task.path(), task.taskNo());
        var url = route(task.no(), shipment, orders.detail(BUYER, task.no()).order().version());
        var body = received(96243, 2);
        assertThat(mini(0, url, body, "anonymous").statusCode()).isEqualTo(401);
        assertThat(mini(BUYER, url, Map.of("lines", List.of()), "empty").statusCode()).isEqualTo(400);
        var duplicated = Map.of("itemKind", "SALE", "itemId", "96243", "acceptedQty", 1);
        assertThat(mini(BUYER, url, Map.of("lines", List.of(duplicated, duplicated)), "twice").statusCode()).isEqualTo(400);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> mini(BUYER, url, body, "once-a").statusCode());
            var other = pool.submit(() -> mini(BUYER, url, body, "once-b").statusCode());
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), other.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(204, 409);
        }
        assertThat(orders.detail(BUYER, task.no()).items().getFirst().acceptedQty()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_delivery_acceptance WHERE order_no=?",
                Integer.class, task.no())).isOne();
    }

    private static String route(String no, String shipment, long version) {
        return "trade/orders/" + no + "/shipments/" + shipment + "/acceptance?version=" + version;
    }

    private static Map<String, ?> received(long id, Object qty) {
        return Map.of("lines", List.of(Map.of("itemKind", "SALE", "itemId", String.valueOf(id), "acceptedQty", qty)));
    }

    private HttpResponse<String> mini(long user, String path, Object body, String key) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/mini/v1/" + path))
                .timeout(Duration.ofSeconds(20));
        if (user > 0) {
            byte[] opaque = new byte[32];
            new SecureRandom().nextBytes(opaque);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(opaque);
            tokens.opsForValue().set("rigour:mall:auth:mini:token:" + token, user + "|1", Duration.ofMinutes(5));
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.header("Idempotency-Key", key).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void twoWarehousesShipSixtyAndFortyWithGiftAndShortOrRejectedItemsNeverCancelTheOrder() throws Exception {
        var first = warehouse(admin, "首批实购仓");
        var last = warehouse(admin, "尾批赠品仓");
        String pathA = "supply/warehouses/" + first.get("id").asString();
        String pathB = "supply/warehouses/" + last.get("id").asString();
        String codeA = first.get("warehouseCode").asString();
        String codeB = last.get("warehouseCode").asString();
        admin.write("POST", pathA + "/receipts", Map.of("requestKey", "stock-first",
                "items", List.of(Map.of("skuId", "8101", "inputUnit", "PIECE", "inputQty", 60))), 201);
        admin.write("POST", pathB + "/receipts", Map.of("requestKey", "stock-last",
                "items", List.of(Map.of("skuId", "8101", "inputUnit", "PIECE", "inputQty", 41))), 201);
        var no = seed(96231, codeA);
        jdbc.update("""
                UPDATE trade_order_item SET ordered_qty=60,unit_price=1,sale_quantity=60,
                    line_discount_amount=12,line_payable_amount=48 WHERE id=96231
                """);
        jdbc.update("""
                INSERT INTO trade_order_item(id,order_no,sale_product_no,product_code,sku_code,default_warehouse_code,
                    spu_name_snapshot,sku_spec_snapshot,ordered_qty,unit_price,sale_quantity,line_discount_amount,line_payable_amount)
                VALUES (96232,?,'ZS41002','CHECK-GOODS','CHECK-A',?,'尾批商品','标准装',40,1,40,8,32)
                """, no, codeB);
        // 同仓同 SKU、同数值主键的赠品必须独立于实购行。
        jdbc.update("""
                INSERT INTO trade_order_gift(id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,default_warehouse_code)
                VALUES (96232,?,'ZP96232','CHECK-A','同款赠品',1,?)
                """, no, codeB);
        var tasks = transactions.execute(tx -> {
            administration.lockOrder(no);
            return supply.createFulfillment(new Create(no, "release-" + no, List.of(
                    new Line("SALE", 96231, "CHECK-A", codeA, 60), new Line("SALE", 96232, "CHECK-A", codeB, 40),
                    new Line("GIFT", 96232, "CHECK-A", codeB, 1))));
        });
        String a = tasks.lines().stream().filter(l -> codeA.equals(l.warehouseCode())).findFirst().orElseThrow().taskNo();
        String b = tasks.lines().stream().filter(l -> codeB.equals(l.warehouseCode())).findFirst().orElseThrow().taskNo();
        String firstShipment = shipBatch(pathA, a);
        assertThat(supply.getFulfillmentProgress(no).stage()).isEqualTo(Stage.PARTIAL_SHIPPED);
        var detail = orders.detail(BUYER, no);
        assertThat(detail.canCancel()).isFalse();
        assertThatThrownBy(() -> orders.act(BUYER, no, detail.order().version(), "partial-stop", true))
                .isInstanceOf(BizException.class);
        assertThat(mini(BUYER, route(no, firstShipment, detail.order().version()), received(96231, 60),
                "first-batch").statusCode()).isEqualTo(204);
        assertThat(orders.detail(BUYER, no).order().orderStatus().name()).isEqualTo("PARTIAL_OUTBOUND");
        String secondShipment = shipBatch(pathB, b);
        var pending = orders.detail(BUYER, no);
        var secondUrl = route(no, secondShipment, pending.order().version());
        assertThat(mini(BUYER, secondUrl, received(96232, 40), "omit-gift").statusCode()).isEqualTo(400);
        signBatch(no, secondShipment, "RC96232", List.of(new AcceptedLine("SALE", 96232, 38, 1),
                new AcceptedLine("GIFT", 96232, 0, 1)));
        assertShipped(no);
        var discrepant = orders.detail(BUYER, no);
        assertThat(discrepant.logistics()).filteredOn(bat -> bat.shipmentNo().equals(firstShipment))
                .singleElement().satisfies(bat -> assertThat(bat.status()).isEqualTo("ACCEPTED"));
        assertThat(discrepant.logistics()).filteredOn(bat -> bat.shipmentNo().equals(secondShipment))
                .singleElement().satisfies(bat -> assertThat(bat.status()).isEqualTo("EXCEPTION"));
        for (var path : List.of(pathA, pathB)) {
            var todo = admin.read(path + "/fulfillment-tasks?stage=PENDING_ACCEPTANCE&keyword=" + no);
            assertThat(todo.get("total").asInt()).isZero();
            assertThat(todo.get("items").isEmpty()).isTrue();
        }
        assertThat(discrepant.logistics()).allSatisfy(batch -> assertThat(batch.canAccept()).isFalse());
        assertThat(mini(BUYER, route(no, secondShipment, discrepant.order().version()), received(96232, 40),
                "overwrite-logistics").statusCode()).isEqualTo(409);
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(item_kind,':',accepted_qty,':',rejected_qty,':',short_qty)
                FROM trade_delivery_acceptance_item WHERE order_item_id=96232 ORDER BY item_kind
                """, String.class)).containsExactly("GIFT:0:1:0", "SALE:38:1:1");
        assertThat(jdbc.queryForObject("SELECT SUM(accepted_qty) FROM trade_order_item WHERE order_no=?", Long.class, no))
                .isEqualTo(98);
        assertThat(jdbc.queryForObject("SELECT received_amount FROM finance_receivable WHERE order_no=?", Long.class, no))
                .isEqualTo(89);
        // 前批本人签收、尾批验真物流签收。只有两条实购行的 60 + 38 件可售后。
        var response = mini(BUYER, "orders/" + no + "/after-sales/options", null, "");
        assertThat(response.statusCode()).isEqualTo(200);
        var options = json.readTree(response.body()).path("items");
        assertThat(options.size()).isEqualTo(2);
        assertThat(options.at("/0/available").asInt()).isEqualTo(60);
        assertThat(options.at("/1/available").asInt()).isEqualTo(38);
        assertThat(options.at("/1/itemKind").asString()).isEqualTo("SALE");
    }

    private String shipBatch(String path, String task) throws Exception {
        var body = Map.of("requestKey", "ship-" + task, "version", 1, "carrierName", "模拟快递", "trackingNo", "WAY" + task);
        var url = path + "/fulfillment-tasks/" + task + "/shipments";
        var result = admin.write("POST", url, body, 201);
        assertThat(admin.write("POST", url, body, 201)).isEqualTo(result);
        return result.get("shipmentNo").asString();
    }

    private void signBatch(String no, String shipment, String receipt, List<AcceptedLine> lines) {
        var accepted = new Acceptance(no, shipment, receipt, TradeOrderAcceptances.Mode.LOGISTICS, null, Instant.now(), null, lines);
        transactions.executeWithoutResult(tx -> {
            administration.lockOrder(no);
            assertThat(signatures.recordAcceptance(accepted)).isTrue();
            assertThat(signatures.recordAcceptance(accepted)).isFalse();
        });
    }

    private void assertShipped(String no) {
        assertThat(supply.getFulfillmentProgress(no).stage()).isEqualTo(Stage.SHIPPED);
        assertThat(orders.detail(BUYER, no).canCancel()).isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM trade_order WHERE order_no=?", String.class, no)).isEqualTo("SHIPPED");
        assertThat(returns.entries(no)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn WHERE order_no=?", Long.class, no)).isZero();
    }

    /** 仅等待隔离数据库时钟跨过回执时刻，避免虚机校时回拨造成已保存轮次暂时不可见。 */
    private Instant receiptTime(SalesReturns.Attempt attempt, int millis) {
        var window = returns.receiptWindow(attempt.refundNo(), attempt.attemptNo());
        var event = window.startedAt().toInstant(ZoneOffset.UTC).plusMillis(millis);
        org.awaitility.Awaitility.await().alias("等待数据库时钟稳定越过退款回执").pollInSameThread()
                .pollDelay(java.time.Duration.ZERO).pollInterval(java.time.Duration.ofMillis(50))
                .atMost(java.time.Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(now()).isAfterOrEqualTo(event.plusSeconds(1)));
        return event;
    }

    private Instant now() {
        return jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class).toInstant(ZoneOffset.UTC);
    }

    private SalesReturns.Attempt cancelled(String no) {
        assertProgress(no, "PENDING", 89, 0);
        var entries = returns.entries(no);
        assertThat(entries).hasSize(1);
        var e = entries.getFirst();
        assertThat(e.kind()).isEqualTo("CANCEL_REFUND");
        assertThat(e.afterSaleNo()).isNull();
        assertThat(e.amount()).isEqualByComparingTo("89");
        assertThat(e.refundStatus()).isEqualTo("PENDING");
        assertThat(e.attemptNo()).isOne();
        return new SalesReturns.Attempt(no, e.refundNo(), e.paymentNo(), e.amount(), e.attemptNo());
    }

    private void assertProgress(String no, String status, int pending, int refunded) {
        var detail = orders.detail(BUYER, no);
        assertThat(detail.canCancel()).isFalse();
        assertThat(detail.canRemind()).isFalse();
        assertThat(detail.refundStatus()).isEqualTo(status);
        assertThat(detail.refundingAmount()).isEqualByComparingTo(String.valueOf(pending));
        assertThat(detail.refundedAmount()).isEqualByComparingTo(String.valueOf(refunded));
        assertThat(detail.canApplyInvoice()).isFalse();
        assertThat(detail.order().paymentStatus()).isEqualTo(OrderPaymentStatus.PAID);
        assertThat(detail.order().payableAmount()).isEqualByComparingTo("89");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order o JOIN finance_receivable r ON r.order_no=o.order_no
                WHERE o.order_no=? AND o.status='CANCELLED' AND o.cancelled_at IS NOT NULL AND o.paid_at IS NOT NULL
                  AND o.goods_amount=100 AND o.discount_amount=20 AND o.freight_amount=9 AND o.payable_amount=89
                  AND o.refund_status=? AND o.refunding_amount=? AND o.refunded_amount=?
                  AND r.received_amount=89 AND r.status='PAID'
                """, Long.class, no, status, pending, refunded)).as(no + " " + status).isOne();
    }

    private record Task(String no, String path, String taskNo) {}

    private Task warehouseTask(long id, int qty) throws Exception {
        var wh = warehouse(admin, "取消验收仓" + id);
        String path = "supply/warehouses/" + wh.get("id").asString();
        String code = wh.get("warehouseCode").asString();
        admin.write("POST", path + "/receipts", Map.of("requestKey", "receive-" + id,
                "items", List.of(Map.of("skuId", "8101", "inputUnit", "PIECE", "inputQty", qty))), 201);
        String no = seed(id, code);
        var task = transactions.execute(tx -> {
            administration.lockOrder(no);
            return supply.createFulfillment(new Create(no, "release-" + no,
                    List.of(new Line("SALE", id, "CHECK-A", code, 2))));
        });
        return new Task(no, path, task.lines().getFirst().taskNo());
    }

    private int ship(Task task) throws Exception {
        return admin.send(task.path() + "/fulfillment-tasks/" + task.taskNo() + "/shipments", "POST",
                Map.of("requestKey", "ship-" + task.no(), "version", 1, "carrierName", "模拟快递",
                        "trackingNo", "WAY" + task.no())).statusCode();
    }

    /** 只在隔离库模拟仓库锁定和公共售后授权。不能用整单撤销，也不能把未发件记作签收、退货入库。 */
    @Test
    void partialStopOnlyRefundsConfirmedUnshippedQuantityAndNeverReleasesTheShippedPart() {
        String no = seed(96251, "WH-STOP");
        jdbc.update("UPDATE trade_order SET status='PARTIAL_SHIPPED' WHERE order_no=?", no);
        jdbc.update("""
                UPDATE trade_order_item SET ordered_qty=100,unit_price=1,sale_quantity=100,shipped_qty=60
                WHERE order_no=?
                """, no);
        jdbc.update("""
                INSERT INTO trade_order_gift(id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,default_warehouse_code)
                VALUES (96251,?,'ZP96251','CHECK-A','同款赠品',1,'WH-STOP')
                """, no);
        var detail = orders.detail(BUYER, no);
        long version = detail.order().version();
        assertThat(detail.canCancel()).isFalse();
        assertThatThrownBy(() -> orders.act(BUYER, no, version, "not-full", true)).isInstanceOf(BizException.class);
        var lock = new StopReceipt(no, version, true, 40, 1);
        for (var invalid : List.of(new StopReceipt(no, version, false, 40, 1),
                new StopReceipt("DD96252", version, true, 40, 1), new StopReceipt(no, version + 1, true, 40, 1),
                new StopReceipt(no, version, true, 41, 1), new StopReceipt(no, version, true, 40, 0))) {
            assertThatThrownBy(() -> simulateStop(no, invalid, false)).isInstanceOf(BizException.class);
        }
        assertThatThrownBy(() -> simulateStop(no, lock, true)).isInstanceOf(IllegalStateException.class);
        assertThat(returns.entries(no)).isEmpty();
        assertThat(orders.detail(BUYER, no).refundStatus()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn WHERE order_no=?", Long.class, no)).isZero();

        var attempt = simulateStop(no, lock, false);
        assertThat(orders.detail(BUYER, no).refundingAmount()).isEqualByComparingTo("32.00");
        refunds.fail(attempt, "NOT_SENT", receiptTime(attempt, 2));
        var retry = refunds.retry(attempt).attempt();
        assertThat(retry.refundNo()).isEqualTo(attempt.refundNo());
        assertThatThrownBy(() -> refunds.confirm(attempt, "WX-OLD-STOP", now())).isInstanceOf(BizException.class);
        var paidAt = receiptTime(retry, 1);
        refunds.confirm(retry, "WX-PART-96251", paidAt);
        refunds.confirm(retry, "WX-PART-96251", paidAt);
        assertThatThrownBy(() -> simulateStop(no, lock, false)).isInstanceOf(BizException.class);
        var after = orders.detail(BUYER, no);
        assertThat(after.order().orderStatus().name()).isEqualTo("PARTIAL_OUTBOUND");
        assertThat(after.order().paymentStatus()).isEqualTo(OrderPaymentStatus.PAID);
        assertThat(after.refundStatus()).isEqualTo("PARTIAL");
        assertThat(after.refundingAmount()).isZero();
        assertThat(after.refundedAmount()).isEqualByComparingTo("32.00");
        assertThat(returns.entries(no)).hasSize(1);
        assertThat(returns.parts(no)).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT r.received_amount-f.refund_amount FROM finance_receivable r
                JOIN finance_refund_txn f ON f.order_no=r.order_no
                JOIN trade_order_item i ON i.order_no=r.order_no
                WHERE r.order_no=? AND f.status='SUCCEEDED' AND r.received_amount=89
                  AND i.shipped_qty=60 AND i.accepted_qty=0
                """, BigDecimal.class, no)).isEqualByComparingTo("57.00");
    }

    /** 固定样本的两行同号，必须分别确认。真实仓库尚无锁定未出库余量的接口。 */
    private record StopReceipt(String order, long version, boolean locked, int goods, int gifts) {}

    private SalesReturns.Attempt simulateStop(String no, StopReceipt stop, boolean rollback) {
        return transactions.execute(tx -> {
            administration.lockOrder(no);
            var head = reads.find(no);
            var lines = reads.lines(head.id());
            assertThat(lines).extracting(line -> line.itemKind()).containsExactlyInAnyOrder("SALE", "GIFT");
            var item = lines.stream().filter(l -> "SALE".equals(l.itemKind())).findFirst().orElseThrow();
            var gift = lines.stream().filter(l -> "GIFT".equals(l.itemKind())).findFirst().orElseThrow();
            if (!stop.locked() || !no.equals(stop.order()) || stop.version() != head.version()
                    || head.workflowStatus() != OrderWorkflowStatus.PARTIAL_SHIPPED
                    || item.quantity() - item.shippedQty() != stop.goods()
                    || gift.quantity() - gift.shippedQty() != stop.gifts() || !returns.entries(no).isEmpty()) {
                throw BizException.stateConflict("未确认全部剩余行停发或状态已改变");
            }
            var originals = returns.payments(no);
            assertThat(originals).hasSize(1);
            var payment = originals.getFirst();
            assertThat(payment.priceVersion()).isEqualTo(head.pricingVersion());
            assertThat(payment.amount()).isEqualByComparingTo(head.payableAmount());
            var none = ReturnSettlement.Processed.NONE;
            var quote = ReturnSettlement.estimate(new ReturnSettlement.Order(no, head.pricingVersion(),
                    head.settlementMode(), head.payableAmount(), payment.amount(), none, ReturnSettlement.Credit.NONE),
                    List.of(new ReturnSettlement.Line(no, item.id(), head.pricingVersion(), item.skuCode(),
                            item.saleQuantity(), 1, item.quantity(), item.subtotal().add(item.lineDiscountAmount()),
                            item.subtotal(), stop.goods(), none)),
                    new ReturnSettlement.Freight(head.freightAmount(), BigDecimal.ZERO, none));
            // 模拟公共售后批准仅退未发的商品，运费未获核准。使用真实退款任务、回执和订单进度事务。
            assertThat(quote.refund()).isEqualByComparingTo("32.00");
            var entry = new OrderReturns.Entry(96251, no, "SH96251", "AR96251", "REFUND_CASH",
                    quote.refund(), "PENDING", "TK96251", payment.number(), null, null, null);
            assertThat(returns.reserve(96251, entry)).isOne();
            assertThat(returns.startAttempt(96251, entry.refundNo(), 1)).isOne();
            assertThat(returns.addEntry(entry)).isOne();
            var attempt = new SalesReturns.Attempt(no, entry.refundNo(), payment.number(), quote.refund(), 1);
            refunds.processing(attempt, receiptTime(attempt, 1));
            if (rollback) throw new IllegalStateException("模拟停发回执事务失败");
            return attempt;
        });
    }

    private String seed(long id, String warehouse) {
        String no = "DD" + id;
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,
                    freight_amount,payable_amount,status,created_at,paid_at,current_price_version_no)
                VALUES (?,?,'PERSONAL','CASH','BUYER96101',100,20,9,89,'TO_SHIP',
                    UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE,UTC_TIMESTAMP(6)-INTERVAL 10 SECOND,1)
                """, id, no);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (?,?,1,'SYSTEM_QUOTE',100,0.8,89)
                """, id, no);
        jdbc.update("""
                INSERT INTO trade_order_item(id,order_no,sale_product_no,product_code,sku_code,default_warehouse_code,
                    spu_name_snapshot,sku_spec_snapshot,ordered_qty,unit_price,sale_quantity,line_discount_amount,line_payable_amount)
                VALUES (?,?,'ZS41001','CHECK-GOODS','CHECK-A',?,'商品','标准装',2,50,2,20,80)
                """, id, no, warehouse);
        jdbc.update("INSERT INTO finance_receivable(id,receivable_no,order_no,receivable_amount) VALUES (?,?,?,89)",
                id, "AR" + id, no);
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                SELECT ?,?,order_no,'WECHAT',?,payable_amount,'SUCCEEDED',paid_at,current_price_version_no
                FROM trade_order WHERE order_no=?
                """, id, "ZF" + id, "WX" + id, no);
        assertThat(payments.settle(no, "WX" + id)).isTrue();
        return no;
    }
}
