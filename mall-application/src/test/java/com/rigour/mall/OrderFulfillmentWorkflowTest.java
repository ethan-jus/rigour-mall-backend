package com.rigour.mall;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.supply.api.OrderFulfillment.Cancel;
import com.rigour.mall.supply.api.OrderFulfillment.Create;
import com.rigour.mall.supply.api.OrderFulfillment.Line;
import com.rigour.mall.supply.api.OrderFulfillment.Progress;
import com.rigour.mall.supply.api.OrderFulfillment.Stage;
import com.rigour.mall.trade.api.OrderAcceptance;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.TradeOrderAcceptances;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.TradeOrderShipments;
import com.rigour.mall.trade.api.TradeOrderShipments.ShippedLine;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 替换交易域和私桶边界。使用真实仓库、目录、库存、审批、权限、事务及 HTTP。 */
class OrderFulfillmentWorkflowTest extends AdminHttpTestSupport {
    @Autowired OrderFulfillment supply;
    @Autowired TransactionTemplate tx;
    @MockitoBean TradeOrderAdministration orders;
    @MockitoBean TradeOrderShipments trade;
    @MockitoBean TradeOrderReads reads;
    @MockitoBean TradeOrderAcceptances recorder;
    @MockitoBean FileStorage storage;

    private Browser admin;

    @BeforeEach
    void login() throws Exception {
        admin = new Browser();
        admin.login("developer", BOOTSTRAP, 200);
        when(orders.lockOrder(anyString())).thenReturn(1L);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static String path(JsonNode warehouse) {
        return "supply/warehouses/" + warehouse.get("id").asString();
    }

    private static Line line(JsonNode warehouse, String kind, int qty) {
        return new Line(kind, 11, "CHECK-A", warehouse.get("warehouseCode").asString(), qty);
    }

    private Progress release(Create command) {
        return tx.execute(status -> supply.createFulfillment(command));
    }

    private void receive(JsonNode warehouse, int qty) throws Exception {
        admin.write("POST", path(warehouse) + "/receipts", Map.of("requestKey", key(),
                "items", List.of(Map.of("skuId", "8101", "inputUnit", "PIECE", "inputQty", qty))), 201);
    }

    private JsonNode stock(JsonNode warehouse) throws Exception {
        return admin.read(path(warehouse) + "/inventory");
    }

    private JsonNode task(JsonNode warehouse, String order) throws Exception {
        return admin.read(path(warehouse) + "/fulfillment-tasks?keyword=" + order).at("/items/0");
    }

    private static Map<String, Object> send(String key, String tracking) {
        return Map.of("requestKey", key, "version", 1, "carrierName", "模拟快递", "trackingNo", tracking);
    }

    @Test
    void reserveAcrossLotsApproveOnlyTheGapAndShipEachReadyWarehouseOnce() throws Exception {
        var local = warehouse(admin, "履约地方仓");
        var other = warehouse(admin, "赠品先发仓");
        receive(local, 10);
        receive(local, 50);
        receive(other, 1);
        String order = "DD-FULL";
        assertThat(supply.getFulfillmentProgress(order).stage()).isEqualTo(Stage.NOT_STARTED);
        var sale = line(local, "SALE", 100);
        var gift = line(other, "GIFT", 1);
        var create = new Create(order, key(), List.of(sale, gift));
        var first = release(create);
        assertThat(first.stage()).isEqualTo(Stage.WAITING_STOCK);
        assertThat(first.lines()).hasSize(2);
        var localTask = task(local, order);
        assertThat(localTask.at("/lines/0/reservedQty").asInt()).isEqualTo(60);
        assertThat(localTask.at("/lines/0/shortageQty").asInt()).isEqualTo(40);
        assertThat(localTask.get("canShip").asBoolean()).isFalse();
        String localShip = path(local) + "/fulfillment-tasks/" + localTask.get("taskNo").asString() + "/shipments";
        var body = send(key(), "SIM-01");
        admin.write("POST", localShip, body, 409);
        var lot = stock(local).at("/lots/0");
        assertThat(lot.get("remainingQty").asInt()).isZero();
        admin.write("POST", path(local) + "/transfers", Map.of("targetWarehouseId", other.get("id").asString(),
                "requestKey", key(), "carrierName", "模拟调拨", "trackingNo", "SIM-T",
                "items", List.of(Map.of("lotId", lot.get("id").asString(),
                        "version", lot.get("version").asLong(), "qty", 1))), 409);
        verifyNoInteractions(trade);

        var ready = task(other, order);
        assertThat(ready.get("canShip").asBoolean()).isTrue();
        assertThat(ready.at("/lines/0/urgentPlanNo").isNull()).isTrue();
        String giftShip = path(other) + "/fulfillment-tasks/" + ready.get("taskNo").asString() + "/shipments";
        var giftBody = send(key(), "SIM-GIFT");
        var shipped = admin.write("POST", giftShip, giftBody, 201);
        assertThat(admin.write("POST", giftShip, giftBody, 201)).isEqualTo(shipped);
        assertThat(admin.write("POST", giftShip, send(giftBody.get("requestKey").toString(), "DIFF"), 409)
                .get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        admin.write("POST", giftShip, send(key(), "ANOTHER"), 409);
        rejectCancel(new Cancel(order, key(), "已发一仓"), ErrorCode.STATE_CONFLICT);
        assertThat(supply.getFulfillmentProgress(order).stage()).isEqualTo(Stage.PARTIAL_SHIPPED);
        assertThat(stock(local).at("/balances/0/reservedQty").asInt()).isEqualTo(60);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM supply_shipment_item i JOIN supply_shipment s ON s.id=i.shipment_id
                WHERE s.order_no=? AND i.order_item_id IS NULL AND i.order_gift_id=11 AND i.is_gift=1
                """, Integer.class, order)).isOne();

        var plans = admin.read("stock-plans?keyword=" + order);
        assertThat(plans.get("total").asLong()).isOne();
        var plan = plans.at("/items/0");
        assertThat(plan.get("planNo")).isEqualTo(localTask.at("/lines/0/urgentPlanNo"));
        assertThat(plan.get("sourceItemKind").asString()).isEqualTo("SALE");
        assertThat(plan.get("sourceLineId").asString()).isEqualTo("11");
        assertThat(plan.get("requestedQty").asInt()).isEqualTo(40);
        assertThat(plan.get("sourceShortageQty").asInt()).isEqualTo(40);
        assertThat(plan.get("status").asString()).isEqualTo("APPROVED");
        assertThat(plan.get("approvedQty").asInt()).isEqualTo(40);
        assertThat(plan.get("actions").toString()).doesNotContain("stockPlans.review");
        String id = plan.get("id").asString();
        var detail = admin.read("stock-plans/" + id);
        assertThat(detail.get("reviews").size()).isZero();
        assertThat(detail.at("/items/0/approvedQty").asInt()).isEqualTo(40);
        String item = detail.at("/items/0/id").asString();
        admin.write("POST", "stock-plans/" + id + "/reviews",
                Map.of("version", 1, "requestKey", key(), "decision", "APPROVED"), 409);
        assertThat(admin.get("stock-plans/" + id + "/export").body())
                .contains("订单加急", order, "SALE", "订单行当前缺口");
        dispatch(id, item, 1, 40, 201);
        assertThat(task(local, order).at("/lines/0/reservedQty").asInt()).isEqualTo(60);
        inspect(id, 2, 30, 10);
        assertThat(task(local, order).at("/lines/0/shortageQty").asInt()).isEqualTo(10);
        assertThat(stock(local).at("/balances/0/reservedQty").asInt()).isEqualTo(90);
        dispatch(id, item, 3, 10, 201);
        inspect(id, 4, 10, 0);
        assertThat(release(new Create(order, create.requestKey(), List.of(gift, sale)))).isEqualTo(first);
        assertThat(task(local, order).get("canShip").asBoolean()).isTrue();

        doThrow(BizException.stateConflict("模拟交易拒绝实发")).doNothing().when(trade).recordShipment(any());
        admin.write("POST", localShip, body, 409);
        assertThat(stock(local).at("/balances/0/reservedQty").asInt()).isEqualTo(100);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM supply_shipment WHERE order_no=?", Integer.class, order))
                .isOne();
        assertThat(task(local, order).get("canShip").asBoolean()).isTrue();
        admin.write("POST", localShip, body, 201);
        assertThat(stock(local).at("/balances/0/reservedQty").asInt()).isZero();
        assertThat(supply.getFulfillmentProgress(order).stage()).isEqualTo(Stage.SHIPPED);
        assertThat(task(local, order).get("trackingNo").asString()).isEqualTo("SIM-01");
        var calls = ArgumentCaptor.forClass(TradeOrderShipments.Shipment.class);
        verify(trade, times(3)).recordShipment(calls.capture());
        assertThat(calls.getAllValues().getFirst().lines()).containsExactly(new ShippedLine("GIFT", 11, 1));
        assertThat(calls.getValue().lines()).containsExactly(new ShippedLine("SALE", 11, 100));
        assertThat(calls.getValue().shippedAt().getNano() % 1000).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT SUM(delta_reserved) FROM supply_inventory_ledger
                WHERE warehouse_id=? AND biz_type='ORDER_DEDUCT'
                """, Integer.class, local.get("id").asLong())).isEqualTo(-100);
    }

    private void dispatch(String plan, String item, int version, int qty, int expected) throws Exception {
        admin.write("POST", "stock-plans/" + plan + "/deliveries",
                Map.of("version", version, "requestKey", key(), "carrierName", "模拟供货",
                        "trackingNo", key(), "shippedOn", "2026-12-16",
                        "items", List.of(Map.of("planItemId", item, "shippedQty", qty))), expected);
    }

    private void inspect(String plan, int version, int good, int rejected) throws Exception {
        String arrival = "arrivals/" + plan;
        var line = admin.read(arrival).get("deliveryItems").values().stream()
                .filter(row -> row.get("pendingQty").asInt() > 0).findFirst().orElseThrow();
        var body = Map.of("version", version, "requestKey", key(), "remark", "验收差异",
                "items", List.of(Map.of("deliveryItemId", line.get("id").asString(),
                        "qualifiedQty", good, "rejectedQty", rejected)));
        String url = arrival + "/deliveries/" + line.get("deliveryId").asString() + "/receipts";
        admin.write("POST", url, body, 201);
        admin.write("POST", url, body, 409);
    }

    @Test
    void concurrentRequestsAndConflictingReplaysDoNotDoubleBook() throws Exception {
        var warehouse = warehouse(admin, "并发争用仓");
        receive(warehouse, 60);
        var line = line(warehouse, "SALE", 100);
        var a = new Create("DD-RACE-A", key(), List.of(line));
        var b = new Create("DD-RACE-B", key(), List.of(line));
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(3)) {
            var results = List.of(a, b, a).stream().map(c -> pool.submit(() -> {
                start.await();
                return release(c);
            })).toList();
            start.countDown();
            var first = results.getFirst().get();
            var second = results.get(1).get();
            assertThat(results.getLast().get()).isEqualTo(first);
            assertThat(List.of(first.lines().getFirst().shortageQty(), second.lines().getFirst().shortageQty()))
                    .containsExactlyInAnyOrder(40, 100);
        }
        assertThat(stock(warehouse).at("/balances/0/reservedQty").asInt()).isEqualTo(60);
        assertThat(admin.read("stock-plans?keyword=DD-RACE-").get("total").asInt()).isEqualTo(2);
        reject(new Create(a.orderNo(), key(), a.lines()), ErrorCode.STATE_CONFLICT);
        reject(new Create(b.orderNo(), a.requestKey(), a.lines()), ErrorCode.IDEMPOTENCY_KEY_REUSED);
        reject(new Create(a.orderNo(), a.requestKey(), List.of(line(warehouse, "SALE", 99))),
                ErrorCode.IDEMPOTENCY_KEY_REUSED);
        assertThatThrownBy(() -> supply.cancelFulfillment(new Cancel(a.orderNo(), key(), "没有外层事务")))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    }

    private void cancel(Cancel command) {
        tx.executeWithoutResult(status -> supply.cancelFulfillment(command));
    }

    private void rejectCancel(Cancel command, ErrorCode code) {
        assertThatThrownBy(() -> cancel(command)).isInstanceOfSatisfying(BizException.class,
                ex -> assertThat(ex.errorCode()).isEqualTo(code));
    }

    @Test
    void inboundLeavesRoomToReleaseEveryReservedPiece() throws Exception {
        var local = warehouse(admin, "预占上限仓");
        receive(local, 1);
        var order = "DD-CAPACITY";
        release(new Create(order, key(), List.of(line(local, "SALE", 1))));
        admin.write("POST", path(local) + "/receipts", Map.of("requestKey", key(),
                "items", List.of(Map.of("skuId", "8101", "inputUnit", "PIECE", "inputQty", Integer.MAX_VALUE))), 409);
        var before = stock(local);
        assertThat(before.get("lots").size()).isOne();
        assertThat(before.at("/balances/0/availableQty").asInt()).isZero();
        assertThat(before.at("/balances/0/reservedQty").asInt()).isOne();
        receive(local, Integer.MAX_VALUE - 1);
        cancel(new Cancel(order, key(), "核对库存上限"));
        var after = stock(local);
        assertThat(after.at("/balances/0/availableQty").asInt()).isEqualTo(Integer.MAX_VALUE);
        assertThat(after.at("/balances/0/reservedQty").asInt()).isZero();
    }

    @Test
    void cancellationReturnsExactLotsAndReallocatesOnlyToLiveOrdersOnce() throws Exception {
        String order = "DD-STOP";
        rejectCancel(new Cancel(order, key(), "未接单"), ErrorCode.STATE_CONFLICT);
        var local = warehouse(admin, "撤单批次仓");
        var other = warehouse(admin, "撤单赠品仓");
        receive(local, 2);
        receive(local, 5);
        receive(other, 1);
        var original = release(new Create(order, key(), List.of(line(local, "SALE", 10), line(other, "GIFT", 1))));
        release(new Create("DD-NEXT", key(), List.of(line(local, "SALE", 3))));
        var command = new Cancel(order, key(), "交易已核准撤单");
        rejectCancel(new Cancel(order, key(), " "), ErrorCode.INVALID_PARAMETER);
        tx.executeWithoutResult(status -> {
            supply.cancelFulfillment(command);
            status.setRollbackOnly();
        });
        assertThat(supply.getFulfillmentProgress(order)).isEqualTo(original);
        assertThat(stock(local).at("/balances/0/reservedQty").asInt()).isEqualTo(7);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var attempts = List.of(1, 2).stream().map(i -> pool.submit(() -> {
                start.await();
                cancel(command);
                return supply.getFulfillmentProgress(order);
            })).toList();
            start.countDown();
            for (var result : attempts) {
                assertThat(result.get()).isEqualTo(new Progress(order, Stage.CANCELLED, List.of()));
            }
        }
        rejectCancel(new Cancel(order, command.requestKey(), "换原因"), ErrorCode.IDEMPOTENCY_KEY_REUSED);
        rejectCancel(new Cancel(order, key(), command.reason()), ErrorCode.STATE_CONFLICT);
        assertThat(supply.getFulfillmentProgress("DD-NEXT").stage()).isEqualTo(Stage.READY_TO_SHIP);
        var after = stock(local);
        assertThat(after.at("/balances/0/reservedQty").asInt()).isEqualTo(3);
        assertThat(after.at("/balances/0/availableQty").asInt()).isEqualTo(4);
        assertThat(after.get("lots").size()).isEqualTo(2);
        assertThat(after.at("/lots/0/remainingQty").asInt()).isEqualTo(4);
        assertThat(after.at("/lots/1/remainingQty").asInt()).isZero();
        assertThat(stock(other).at("/balances/0/availableQty").asInt()).isOne();
        assertThat(admin.read(path(local) + "/fulfillment-tasks?keyword=" + order).get("total").asInt()).isZero();
        var plan = admin.read("stock-plans?status=APPROVED&keyword=" + order).at("/items/0");
        assertThat(plan.get("sourceCancelled").asBoolean()).isTrue();
        assertThat(plan.get("sourceShortageQty").isNull()).isTrue();
        assertThat(plan.get("remainingQty").asInt()).isEqualTo(3);
        admin.write("POST", "stock-plans/" + plan.get("id").asString() + "/reviews",
                Map.of("version", 1, "requestKey", key(), "decision", "APPROVED"), 409);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM supply_inventory_ledger
                WHERE warehouse_id=? AND biz_type='ORDER_RELEASE'
                """, Integer.class, local.get("id").asLong())).isEqualTo(2);
        verifyNoInteractions(trade);
    }

    @Test
    void shippingAndCancellationCannotBothConsumeTheSameReservation() throws Exception {
        var local = warehouse(admin, "撤销与出库并发仓");
        String order = "DD-RACE-STOP";
        receive(local, 2);
        var ready = release(new Create(order, key(), List.of(line(local, "SALE", 2))));
        String ship = path(local) + "/fulfillment-tasks/" + ready.lines().getFirst().taskNo() + "/shipments";
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var dispatch = pool.submit(() -> {
                start.await();
                return admin.send(ship, "POST", send(key(), "RACE")).statusCode();
            });
            var cancellation = pool.submit(() -> {
                start.await();
                try {
                    cancel(new Cancel(order, key(), "并发撤销"));
                    return true;
                } catch (BizException ex) {
                    assertThat(ex.errorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
                    return false;
                }
            });
            start.countDown();
            boolean cancelled = cancellation.get();
            assertThat(dispatch.get()).isEqualTo(cancelled ? 409 : 201);
            assertThat(supply.getFulfillmentProgress(order).stage())
                    .isEqualTo(cancelled ? Stage.CANCELLED : Stage.SHIPPED);
            var balance = stock(local).at("/balances/0");
            assertThat(balance.get("availableQty").asInt()).isEqualTo(cancelled ? 2 : 0);
            assertThat(balance.get("reservedQty").asInt()).isZero();
            verify(trade, times(cancelled ? 0 : 1)).recordShipment(any());
        }
    }

    @Test
    void approvedAndInTransitGoodsRemainReceivableAfterCancellation() throws Exception {
        var warehouse = warehouse(admin, "已采购撤单仓");
        String order = "DD-BOUGHT";
        release(new Create(order, key(), List.of(line(warehouse, "SALE", 6))));
        release(new Create("DD-WAITING", key(), List.of(line(warehouse, "SALE", 4))));
        String plan = admin.read("stock-plans?keyword=" + order).at("/items/0/id").asString();
        String item = admin.read("stock-plans/" + plan).at("/items/0/id").asString();
        dispatch(plan, item, 1, 3, 201);
        cancel(new Cancel(order, key(), "已线下采购"));
        var kept = admin.read("stock-plans/" + plan).get("plan");
        assertThat(kept.get("sourceCancelled").asBoolean()).isTrue();
        assertThat(kept.get("status").asString()).isEqualTo("APPROVED");
        assertThat(kept.get("remainingQty").asInt()).isEqualTo(3);
        inspect(plan, 2, 2, 1);
        assertThat(supply.getFulfillmentProgress("DD-WAITING").lines().getFirst().reservedQty()).isEqualTo(2);
        dispatch(plan, item, 3, 5, 409);
        dispatch(plan, item, 3, 3, 201);
        inspect(plan, 4, 3, 0);
        assertThat(supply.getFulfillmentProgress("DD-WAITING").stage()).isEqualTo(Stage.READY_TO_SHIP);
        assertThat(supply.getFulfillmentProgress(order).stage()).isEqualTo(Stage.CANCELLED);
        assertThat(stock(warehouse).at("/balances/0/availableQty").asInt()).isOne();
        assertThat(admin.get("stock-plans/" + plan + "/export").body()).contains("原单已撤");
        verifyNoInteractions(trade);
    }

    @Test
    void transferOnlyReplenishesQualifiedPiecesAndReducesTheOpenPurchaseLimit() throws Exception {
        var source = warehouse(admin, "调拨补货转出仓");
        var target = warehouse(admin, "调拨补货转入仓");
        receive(source, 10);
        String order = "DD-TRANSFER";
        var result = release(new Create(order, key(), List.of(line(target, "SALE", 10))));
        var no = result.lines().getFirst().urgentPlanNo();
        String id = admin.read("stock-plans?keyword=" + no).at("/items/0/id").asString();
        String plan = "stock-plans/" + id;
        var lot = stock(source).at("/lots/0");
        admin.write("POST", path(source) + "/transfers", Map.of("requestKey", key(),
                "targetWarehouseId", target.get("id").asString(), "carrierName", "模拟调拨", "trackingNo", key(),
                "items", List.of(Map.of("lotId", lot.get("id").asString(), "version", 1, "qty", 10))), 201);
        assertThat(task(target, order).at("/lines/0/reservedQty").asInt()).isZero();
        var transfer = stock(target).at("/transfers/0");
        String sign = "supply/warehouses/transfers/" + transfer.get("id").asString() + "/receipts";
        admin.write("POST", sign, Map.of("requestKey", key(), "version", 1, "items", List.of(Map.of(
                "itemId", transfer.at("/items/0/id").asString(), "qualifiedQty", 6, "shortQty", 3,
                "rejectedQty", 1, "reason", "测试差异"))), 201);
        var updated = admin.read(plan);
        assertThat(updated.at("/plan/sourceShortageQty").asInt()).isEqualTo(4);
        assertThat(updated.at("/plan/remainingQty").asInt()).isEqualTo(4);
        assertThat(updated.at("/plan/qualifiedQty").asInt()).isZero();
        assertThat(updated.at("/items/0/remainingQty").asInt()).isEqualTo(4);
        dispatch(id, updated.at("/items/0/id").asString(), 1, 5, 409);
        receive(target, 5);
        assertThat(admin.read(plan).at("/plan/remainingQty").asInt()).isZero();
        assertThat(stock(target).at("/balances/0/availableQty").asInt()).isOne();
        assertThat(supply.getFulfillmentProgress(order).stage()).isEqualTo(Stage.READY_TO_SHIP);
        verifyNoInteractions(trade);
    }

    @Test
    void openApiDistinguishesWarehouseLinesFromPurchasePlanItems() throws Exception {
        var request = HttpRequest.newBuilder(uri("").resolve("/v3/api-docs")).GET().build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        var spec = json.readTree(response.body());
        var schemas = spec.at("/components/schemas");
        assertThat(schemas.at("/FulfillmentTask/properties/lines/items/$ref").asString())
                .endsWith("/FulfillmentTaskLine");
        assertThat(schemas.at("/FulfillmentTaskLine/properties").propertyNames())
                .contains("lineId", "shortageQty", "urgentPlanNo", "itemKind", "acceptedQty", "rejectedQty");
        for (String field : List.of("urgentPlanId", "urgentPlanView")) {
            assertThat(schemas.at("/OrderFulfillmentLine/properties/" + field + "/type").valueStream()
                    .map(JsonNode::asString).toList()).containsExactlyInAnyOrder("string", "null");
        }
        var planView = schemas.at("/OrderFulfillmentLine/properties/urgentPlanView");
        // OpenAPI 3.1 的纯字符串 enum 会排除 null，pattern 仅约束字符串。
        assertThat(planView.has("enum")).isFalse();
        var pattern = planView.get("pattern").asString();
        assertThat("stock-plans").matches(pattern);
        assertThat("arrivals").matches(pattern);
        assertThat("unknown").doesNotMatch(pattern);
        assertThat("stock-plans/1").doesNotMatch(pattern);
        var sale = schemas.at("/OrderItemView/properties/sale");
        assertThat(sale.has("$ref")).isFalse();
        assertThat(sale.has("type")).isFalse();
        assertThat(sale.path("oneOf").valueStream().map(node -> node.path("$ref").asString()).toList())
                .containsExactlyInAnyOrder("#/components/schemas/OrderSaleSnapshot", "#/components/schemas/NullValue");
        assertThat(schemas.at("/NullValue/type").asString()).isEqualTo("null");
        assertThat(schemas.at("/OrderSaleSnapshot/type").asString()).isEqualTo("object");
        assertThat(schemas.at("/OrderSaleSnapshot/properties").propertyNames())
                .contains("unit", "unitName", "quantity", "unitPrice");
        assertThat(schemas.at("/CustomerAcceptance/properties").propertyNames())
                .contains("shipmentNo", "acceptedAt", "proofKeys", "lines");
        assertThat(schemas.at("/CustomerAcceptanceLine/properties/lineId/type").asString()).isEqualTo("string");
        assertThat(schemas.at("/PlanSummary/properties").propertyNames())
                .contains("sourceOrderNo", "sourceItemKind", "sourceLineId", "sourceShortageQty", "sourceCancelled");
    }

    @Test
    void sameSkuSaleAndGiftShipInOneBatchOnlyWithinAssignedWarehouse() throws Exception {
        var warehouse = warehouse(admin, "实购赠品同仓");
        var other = warehouse(admin, "有权限的其他仓");
        receive(warehouse, 1);
        String order = "DD-SAME";
        var first = release(new Create(order, key(), List.of(line(warehouse, "GIFT", 1), line(warehouse, "SALE", 1))));
        assertThat(first.lines()).filteredOn(l -> "GIFT".equals(l.itemKind())).singleElement()
                .satisfies(l -> assertThat(l.shortageQty()).isOne());
        receive(warehouse, 1);
        var ready = task(warehouse, order);
        String ship = path(warehouse) + "/fulfillment-tasks/" + ready.get("taskNo").asString() + "/shipments";
        var body = send(key(), "BOTH");
        admin.write("POST", "system/roles", Map.of("code", "LOCAL_DISPATCH", "name", "本仓出库",
                "enabled", true, "grants", List.of(grant("warehouseDetail", "ALL"),
                        grant("warehouseDetail.ship", "UNIT"))), 201);
        admin.write("POST", "system/accounts",
                account("local-ship", other.get("iamUnitId").asLong(), "LOCAL_DISPATCH"), 201);
        var operator = new Browser();
        operator.login("local-ship", EMPLOYEE_PASSWORD, 200);
        String list = path(warehouse) + "/fulfillment-tasks";
        assertThat(operator.read(list).at("/items/0/canShip").asBoolean()).isFalse();
        operator.write("POST", ship, body, 404);
        verifyNoInteractions(trade);
        var stale = Map.of("requestKey", key(), "version", 2, "carrierName", "模拟快递", "trackingNo", "OTHER");
        assertThat(admin.write("POST", ship, stale, 409).get("code").asString()).isEqualTo("VERSION_CONFLICT");
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var attempts = List.of(1, 2).stream().map(i -> pool.submit(() -> {
                start.await();
                return admin.write("POST", ship, body, 201);
            })).toList();
            start.countDown();
            assertThat(attempts.getFirst().get()).isEqualTo(attempts.getLast().get());
        }
        var call = ArgumentCaptor.forClass(TradeOrderShipments.Shipment.class);
        verify(trade).recordShipment(call.capture());
        assertThat(call.getValue().lines()).containsExactlyInAnyOrder(
                new ShippedLine("SALE", 11, 1), new ShippedLine("GIFT", 11, 1));
        assertThat(stock(warehouse).at("/balances/0/reservedQty").asInt()).isZero();
    }

    @Test
    void urgentReceiptGoesToItsOwnOrderBeforeAnOlderShortageForTheSameSku() throws Exception {
        var target = warehouse(admin, "同款加急仓");
        var line = line(target, "SALE", 5);
        release(new Create("DD-OLDER", key(), List.of(line)));
        var later = release(new Create("DD-LATER", key(), List.of(line)));
        var planNo = later.lines().getFirst().urgentPlanNo();
        String plan = admin.read("stock-plans?keyword=" + planNo).at("/items/0/id").asString();
        String item = admin.read("stock-plans/" + plan).at("/items/0/id").asString();
        dispatch(plan, item, 1, 5, 201);
        inspect(plan, 2, 5, 0);
        assertThat(supply.getFulfillmentProgress("DD-OLDER").lines().getFirst().reservedQty()).isZero();
        assertThat(supply.getFulfillmentProgress("DD-LATER").stage()).isEqualTo(Stage.READY_TO_SHIP);
        verifyNoInteractions(trade);
    }

    private Browser collector(JsonNode warehouse, String name, String role) throws Exception {
        admin.write("POST", "system/accounts",
                account(name, warehouse.get("iamUnitId").asLong(), role), 201);
        var browser = new Browser();
        browser.login(name, EMPLOYEE_PASSWORD, 200);
        return browser;
    }

    private String upload(String employee) throws Exception {
        var login = new Browser().write("POST", "auth/login",
                Map.of("username", employee, "password", EMPLOYEE_PASSWORD), 200);
        var png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", png);
        var body = HttpRequest.BodyPublishers.concat(
                HttpRequest.BodyPublishers.ofString("--proof\r\nContent-Disposition: form-data; "
                        + "name=\"file\"; filename=\"sample.png\"\r\nContent-Type: image/png\r\n\r\n"),
                HttpRequest.BodyPublishers.ofByteArray(png.toByteArray()),
                HttpRequest.BodyPublishers.ofString("\r\n--proof--\r\n"));
        var request = HttpRequest.newBuilder(uri("supply/evidence"))
                .header("Authorization", "Bearer " + login.get("accessToken").asString())
                .header("Content-Type", "multipart/form-data; boundary=proof").POST(body).build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return json.readTree(response.body()).get("key").asString();
    }

    private static Map<String, Object> counted(String kind, int accepted, int rejected) {
        return Map.of("itemKind", kind, "lineId", "11", "acceptedQty", accepted, "rejectedQty", rejected);
    }

    private static Map<String, Object> change(Map<String, Object> body, String field, Object value) {
        var copy = new HashMap<>(body);
        copy.put(field, value);
        return copy;
    }

    @Test
    void staffCountsOnlyTheSelectedBatchAndChecksTotalsAcrossAllBatches() throws Exception {
        var local = warehouse(admin, "同仓分批回单");
        receive(local, 9);
        String order = "DD-SPLIT-STAFF";
        var created = release(new Create(order, key(), List.of(line(local, "SALE", 8), line(local, "GIFT", 1))));
        String list = path(local) + "/fulfillment-tasks";
        String base = list + "/" + created.lines().getFirst().taskNo();
        String last = admin.write("POST", base + "/shipments", send(key(), "SPLIT"), 201)
                .get("shipmentNo").asString();
        // 在隔离库还原同一任务的历史分批。首批只有实购，尾批同一来源拆两行，赠品与实购同号同款。
        jdbc.update("""
                INSERT INTO supply_shipment(id,shipment_no,task_id,order_no,warehouse_id,shipped_at)
                SELECT 78101,'PS-FIRST',task_id,order_no,warehouse_id,shipped_at
                FROM supply_shipment WHERE shipment_no=?
                """, last);
        jdbc.update("""
                UPDATE supply_shipment_item i JOIN supply_shipment s ON s.id=i.shipment_id
                SET i.shipped_qty=3 WHERE s.shipment_no=? AND i.is_gift=0
                """, last);
        jdbc.update("""
                INSERT INTO supply_shipment_item(id,shipment_id,order_item_id,sku_id,is_gift,shipped_qty)
                SELECT 78102,id,11,8101,0,1 FROM supply_shipment WHERE shipment_no=?
                UNION ALL SELECT 78103,78101,11,8101,0,4
                """, last);
        when(reads.deliveryReceipts(List.of(order))).thenReturn(List.of(
                new TradeOrderReads.DeliveryReceipt(order, "PS-FIRST", "BUYER-FIRST", LocalDateTime.now(), false, true)));
        var first = admin.read(list + "?shipmentNo=PS-FIRST").at("/items/0");
        assertThat(first.at("/lines/0/batchShippedQty").asInt()).isEqualTo(4);
        assertThat(first.at("/lines/1/batchShippedQty").asInt()).isZero();
        assertThat(first.get("canAccept").asBoolean()).isFalse();
        var pending = admin.read(list + "?stage=PENDING_ACCEPTANCE");
        assertThat(pending.get("total").asInt()).isOne();
        var row = pending.at("/items/0");
        assertThat(row.get("shipmentNo").asString()).isEqualTo(last);
        assertThat(row.at("/lines/0/shippedQty").asInt()).isEqualTo(8);
        assertThat(row.at("/lines/0/batchShippedQty").asInt()).isEqualTo(4);
        assertThat(row.at("/lines/0/quantity").asInt()).isEqualTo(8);
        assertThat(row.at("/lines/0/shortageQty").asInt()).isZero();
        assertThat(row.at("/lines/1/batchShippedQty").asInt()).isOne();
        admin.write("POST", "system/roles", Map.of("code", "SIGN_SPLIT", "name", "分批回单录入",
                "enabled", true, "grants", List.of(grant("warehouseDetail", "ALL"),
                        grant("warehouseDetail.accept", "UNIT"))), 201);
        var operator = collector(local, "split-staff", "SIGN_SPLIT");
        var files = new AtomicLong(78000);
        when(storage.upload(any(), any())).thenAnswer(call -> {
            long id = files.incrementAndGet();
            return new FileStorage.Metadata(id, FileStorage.Bucket.PRIVATE, "dev/acceptance/" + id + ".png",
                    "凭证.png", "image/png", 100, "mock", FileStorage.Uploader.STAFF, 1, Instant.now());
        });
        var sale = counted("SALE", 4, 0);
        var gift = counted("GIFT", 1, 0);
        String url = base + "/acceptances";
        Map<String, Object> body = Map.of("requestKey", key(), "version", row.get("version").asLong(),
                "shipmentNo", last, "acceptedAt", Instant.now().toString(), "proofKeys", List.of(upload("split-staff")),
                "lines", List.of(sale, gift));
        operator.write("POST", url, change(body, "lines", List.of(sale)), 400);
        operator.write("POST", url, change(body, "lines", List.of(counted("SALE", 8, 0), gift)), 400);
        jdbc.update("UPDATE supply_shipment_item SET shipped_qty=3 WHERE id=78103");
        assertThat(task(local, order).get("canAccept").asBoolean()).isFalse();
        operator.write("POST", url, body, 409);
        jdbc.update("UPDATE supply_shipment_item SET shipped_qty=4 WHERE id=78103");
        jdbc.update("UPDATE supply_shipment_item SET sku_id=8102 WHERE id=78102");
        operator.write("POST", url, body, 409);
        jdbc.update("UPDATE supply_shipment_item SET sku_id=8101 WHERE id=78102");
        verifyNoInteractions(recorder);
        when(recorder.recordAcceptance(any())).thenReturn(true);
        var result = operator.write("POST", url, body, 201);
        assertThat(operator.write("POST", url, body, 201)).isEqualTo(result);
        verify(recorder).recordAcceptance(any());
        var signed = admin.read(list + "?shipmentNo=" + last).at("/items/0");
        assertThat(signed.at("/lines/0/acceptedQty").asInt()).isEqualTo(4);
        assertThat(signed.at("/lines/1/acceptedQty").asInt()).isOne();
        assertThat(admin.read(list + "?stage=PENDING_ACCEPTANCE").get("total").asInt()).isZero();
    }

    @Test
    void collectOneBatchFromAuthorizedStaffIncludingGiftsAndRollBackTradeFailures() throws Exception {
        var local = warehouse(admin, "客户回单仓");
        var outside = warehouse(admin, "其他回单仓");
        String order = "DD-RECEIPT";
        receive(local, 4);
        var created = release(new Create(order, key(), List.of(line(local, "SALE", 3), line(local, "GIFT", 1))));
        String taskNo = created.lines().getFirst().taskNo();
        String base = path(local) + "/fulfillment-tasks/" + taskNo;
        String url = base + "/acceptances";
        String shipment = admin.write("POST", base + "/shipments", send(key(), "SIGNED"), 201)
                .get("shipmentNo").asString();
        jdbc.update("UPDATE supply_shipment SET status='DELIVERED' WHERE shipment_no=?", shipment);
        var shipped = task(local, order);
        assertThat(shipped.get("canAccept").asBoolean()).isTrue();
        assertThat(shipped.get("acceptanceNo").isNull()).isTrue();
        assertThat(shipped.at("/lines/0/acceptedQty").isNull()).isTrue();
        admin.write("POST", "system/roles", Map.of("code", "SIGN_LOCAL", "name", "回单录入",
                "enabled", true, "grants", List.of(grant("warehouseDetail", "ALL"),
                        grant("warehouseDetail.accept", "UNIT"))), 201);
        var operator = collector(local, "proof-local", "SIGN_LOCAL");
        var other = collector(outside, "proof-other", "SIGN_LOCAL");
        String proof = upload("proof-local");
        String expired = upload("proof-local");
        String foreign = upload("proof-other");
        jdbc.update("UPDATE supply_evidence SET created_at=UTC_TIMESTAMP()-INTERVAL 2 DAY WHERE file_key=?", expired);
        var sale = counted("SALE", 2, 1);
        var gift = counted("GIFT", 1, 0);
        var acceptedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var fileIds = new AtomicLong(7000);
        var stored = new ConcurrentHashMap<Long, String>();
        when(storage.upload(any(), any())).thenAnswer(invocation -> {
            long id = fileIds.incrementAndGet();
            String objectKey = "dev/acceptance/" + id + ".png";
            stored.put(id, objectKey);
            return new FileStorage.Metadata(id, FileStorage.Bucket.PRIVATE, objectKey, "凭证.png", "image/png",
                    100, "mock", FileStorage.Uploader.STAFF, 1, acceptedAt);
        });
        when(storage.deleteAll(any(), any())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(1);
            ids.forEach(stored::remove);
            return List.of();
        });
        Map<String, Object> body = Map.of("requestKey", key(), "version", shipped.get("version").asLong(),
                "shipmentNo", shipment, "acceptedAt", acceptedAt.toString(), "proofKeys", List.of(proof),
                "lines", List.of(sale, gift));
        String list = path(local) + "/fulfillment-tasks";
        assertThat(other.read(list).at("/items/0/canAccept").asBoolean()).isFalse();
        other.write("POST", url, body, 404);
        operator.write("POST", url, change(body, "version", 1), 409);
        operator.write("POST", url, change(body, "shipmentNo", "PS-OTHER"), 409);
        operator.write("POST", url, change(body, "acceptedAt", Instant.EPOCH.toString()), 400);
        operator.write("POST", url, change(body, "acceptedAt", acceptedAt.plusSeconds(3600).toString()), 400);
        for (var invalid : List.of(List.of(sale), List.of(sale, sale), List.of(sale, gift, gift),
                List.of(counted("SALE", 2, 0), gift), List.of(counted("SALE", 3, 1), gift),
                List.of(counted("SALE", -1, 4), gift), List.of(sale, change(gift, "lineId", "12")),
                List.of(sale, change(gift, "lineId", "9999999999999999999")))) {
            operator.write("POST", url, change(body, "lines", invalid), 400);
        }
        for (var keys : List.of(List.of(), List.of(expired), List.of(proof, proof), List.of(proof, foreign))) {
            operator.write("POST", url, change(body, "proofKeys", keys), 400);
        }
        // 不允许按 SKU 或同号实购行代替实际批次缺失的赠品来源。
        jdbc.update("""
                UPDATE supply_shipment_item i JOIN supply_shipment s ON s.id=i.shipment_id
                SET i.order_gift_id=NULL WHERE s.shipment_no=? AND i.is_gift=1
                """, shipment);
        operator.write("POST", url, body, 409);
        jdbc.update("""
                UPDATE supply_shipment_item i JOIN supply_shipment s ON s.id=i.shipment_id
                SET i.order_gift_id=11 WHERE s.shipment_no=? AND i.is_gift=1
                """, shipment);
        // 交易已通过买家入口签收时，列表关闭登记，旧页面发来的提交也必须拒绝。
        var head = mock(OrderHead.class);
        when(head.id()).thenReturn(1L);
        when(head.orderNo()).thenReturn(order);
        when(reads.heads(List.of(order))).thenReturn(List.of(head));
        when(reads.acceptances(1L)).thenReturn(List.of(new OrderAcceptance(shipment, "BUYER-ACK", LocalDateTime.now())));
        when(reads.deliveryReceipts(List.of(order))).thenReturn(List.of(
                new TradeOrderReads.DeliveryReceipt(order, shipment, "BUYER-ACK", LocalDateTime.now(), false, true)));
        var buyerSigned = operator.read(list).at("/items/0");
        assertThat(buyerSigned.get("tradeReceiptStatus").asString()).isEqualTo("ACCEPTED");
        assertThat(buyerSigned.get("canAccept").asBoolean()).isFalse();
        assertThat(buyerSigned.get("acceptanceBlockedReason").asString()).contains("交易侧已签收");
        assertThat(buyerSigned.at("/lines/0/acceptedQty").isNull()).isTrue();
        operator.write("POST", url, body, 409);
        verifyNoInteractions(recorder);
        when(reads.acceptances(1L)).thenReturn(List.of());
        when(reads.deliveryReceipts(List.of(order))).thenReturn(List.of());
        clearInvocations(storage);
        when(recorder.recordAcceptance(any())).thenThrow(BizException.stateConflict("模拟交易拒绝签收"))
                .thenReturn(false, true);
        operator.write("POST", url, body, 409);
        operator.write("POST", url, body, 409);
        verify(storage, times(2)).deleteAll(any(), any());
        assertThat(stored).isEmpty();
        assertThat(jdbc.queryForObject("SELECT biz_id FROM supply_evidence WHERE file_key=?", Long.class, proof))
                .isNull();
        assertThat(task(local, order).get("acceptanceNo").isNull()).isTrue();

        var start = new CountDownLatch(1);
        String number;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var attempts = List.of(body, change(body, "lines", List.of(gift, sale))).stream().map(form ->
                    pool.submit(() -> {
                        start.await();
                        return operator.write("POST", url, form, 201);
                    })).toList();
            start.countDown();
            var response = attempts.getFirst().get();
            assertThat(attempts.getLast().get()).isEqualTo(response);
            number = response.get("acceptanceNo").asString();
        }
        when(reads.acceptances(1L)).thenReturn(List.of(new OrderAcceptance(shipment, number, LocalDateTime.now())));
        assertThat(operator.write("POST", url, body, 201).get("acceptanceNo").asString()).isEqualTo(number);
        operator.write("POST", url, change(body, "requestKey", key()), 409);
        assertThat(operator.write("POST", url, change(body, "lines", List.of(counted("SALE", 3, 0), gift)), 409)
                .get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_REUSED");

        var captured = ArgumentCaptor.forClass(TradeOrderAcceptances.Acceptance.class);
        verify(recorder, times(3)).recordAcceptance(captured.capture());
        var call = captured.getValue();
        assertThat(call.acceptanceNo()).isEqualTo(number);
        assertThat(call.orderNo()).isEqualTo(order);
        assertThat(call.shipmentNo()).isEqualTo(shipment);
        assertThat(call.acceptedAt()).isEqualTo(acceptedAt);
        assertThat(call.acceptMode()).isEqualTo(TradeOrderAcceptances.Mode.STAFF_PROOF);
        assertThat(call.confirmerId()).isEqualTo(jdbc.queryForObject(
                "SELECT created_by FROM supply_evidence WHERE file_key=?", Long.class, proof));
        assertThat(stored).hasSize(1);
        assertThat(call.proofKeys()).containsExactly(stored.values().iterator().next());
        assertThat(call.lines()).containsExactlyInAnyOrder(
                new TradeOrderAcceptances.AcceptedLine("SALE", 11, 2, 1),
                new TradeOrderAcceptances.AcceptedLine("GIFT", 11, 1, 0));
        assertThat(jdbc.queryForObject("SELECT status FROM supply_shipment WHERE shipment_no=?", String.class, shipment))
                .isEqualTo("EXCEPTION");
        var signed = operator.read(list).at("/items/0");
        assertThat(signed.get("canAccept").asBoolean()).isFalse();
        assertThat(signed.get("acceptanceNo").asString()).isEqualTo(number);
        assertThat(signed.at("/lines/0/acceptedQty").asInt()).isEqualTo(2);
        assertThat(signed.at("/lines/0/rejectedQty").asInt()).isOne();
        assertThat(signed.at("/lines/1/acceptedQty").asInt()).isOne();
        assertThat(signed.at("/lines/1/rejectedQty").asInt()).isZero();
        assertThat(signed.at("/proofKeys/0").asString()).isEqualTo(proof);
        assertThat(other.read(list).at("/items/0/proofKeys").size()).isZero();
        assertThat(operator.download("supply/evidence/" + proof).statusCode()).isEqualTo(200);
        assertThat(other.download("supply/evidence/" + proof).statusCode()).isEqualTo(404);
        assertThat(stock(local).at("/balances/0/availableQty").asInt()).isZero();
    }

    private void reject(Create command, ErrorCode expected) {
        assertThatThrownBy(() -> release(command)).isInstanceOfSatisfying(BizException.class,
                ex -> assertThat(ex.errorCode()).isEqualTo(expected));
    }

    @Test
    void invalidLinesRollBackTheWholeReleaseAndWarehouseScopeIsEnforced() throws Exception {
        var source = warehouse(admin, "权限核对仓");
        var outside = warehouse(admin, "其他仓");
        var sale = line(source, "SALE", 1);
        receive(source, 1);
        reject(new Create("DD-INVALID", key(), List.of(sale, line(outside, "SALE", 1))), ErrorCode.INVALID_PARAMETER);
        reject(new Create("DD-INVALID", key(), List.of(line(source, "SALE", 0))), ErrorCode.INVALID_PARAMETER);
        reject(new Create("DD-INVALID", key(), List.of(line(source, "OTHER", 1))), ErrorCode.INVALID_PARAMETER);
        reject(new Create("DD-INVALID", key(), List.of(new Line("SALE", 2, "CHECK-A", null, 2))),
                ErrorCode.STATE_CONFLICT);
        reject(new Create("DD-INVALID", key(), List.of(sale,
                new Line("GIFT", 11, "MISSING", outside.get("warehouseCode").asString(), 1))), ErrorCode.STATE_CONFLICT);
        assertThat(stock(source).at("/balances/0/availableQty").asInt()).isOne();
        assertThat(supply.getFulfillmentProgress("DD-INVALID").stage()).isEqualTo(Stage.NOT_STARTED);
        var first = release(new Create("DD-VALID", key(), List.of(sale, line(source, "GIFT", 1))));
        assertThat(first.lines().stream().map(OrderFulfillment.LineProgress::taskNo).distinct().count()).isOne();
        String tasks = path(source) + "/fulfillment-tasks";
        String ship = tasks + "/" + first.lines().getFirst().taskNo() + "/shipments";
        assertThat(new Browser().get(tasks).statusCode()).isEqualTo(401);
        new Browser().write("POST", ship, send(key(), "SIM"), 401);
        admin.write("POST", ship, Map.of(), 400);
        admin.write("POST", ship, send(key(), "SIM"), 409);
        admin.write("POST", "system/accounts", account("scope-check", outside.get("iamUnitId").asLong(), "WAREHOUSE"), 201);
        var operator = new Browser();
        operator.login("scope-check", EMPLOYEE_PASSWORD, 200);
        assertThat(operator.get(tasks).statusCode()).isEqualTo(404);
        operator.write("POST", ship, send(key(), "SIM"), 403);
        verifyNoInteractions(trade);
    }
}
