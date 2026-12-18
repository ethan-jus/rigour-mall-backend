package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.trade.api.OrderAcceptance;
import com.rigour.mall.trade.api.OrderReadEvent;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.trade.OrderFulfillmentDispatcher;
import com.rigour.mall.usecase.trade.OrderFulfillmentRelease;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

/** 仅替换对象存储。从模拟到账流水开始，核验实际放行、分仓、出库和员工签收。 */
@TestPropertySource(properties = "mall.trade.fulfillment.cron=-")
class WarehouseTradeWorkflowTest extends AdminHttpTestSupport {
    private static final String ORDER = "DD126160017817604098";
    private static final String PAYMENT = "WX-QA-WAREHOUSE";
    private static final long ORDER_ID = 83201L;
    private static final long LINE_ID = 83202L;

    @Autowired OrderFulfillmentRelease releases;
    @Autowired OrderFulfillmentDispatcher dispatcher;
    @Autowired TradeOrderReads orders;
    @MockitoBean FileStorage storage;

    private final Browser admin = new Browser();
    private String token;

    @Test
    void onlyLastSignedWarehouseCompletesTheReleasedOrderDespiteReplays() throws Exception {
        var sequence = new AtomicLong(9000);
        when(storage.upload(any(), any())).thenAnswer(call -> {
            var upload = call.getArgument(0, FileStorage.Upload.class);
            assertThat(upload.bucket()).isEqualTo(FileStorage.Bucket.PRIVATE);
            assertThat(upload.uploader()).isEqualTo(FileStorage.Uploader.STAFF);
            assertThat(upload.originalName()).isEqualTo("凭证.png");
            assertThat(upload.mimeType()).isEqualTo("image/png");
            long fileId = sequence.incrementAndGet();
            return new FileStorage.Metadata(fileId, upload.bucket(), "dev/acceptance/" + fileId + ".png",
                    upload.originalName(), upload.mimeType(), upload.size(), "digest", upload.uploader(),
                    upload.uploaderId(), Instant.now());
        });
        token = admin.write("POST", "auth/login", Map.of("username", "developer", "password", BOOTSTRAP), 200)
                .get("accessToken").asString();
        admin.login("developer", BOOTSTRAP, 200);
        var sale = warehouse(admin, "联调实购仓");
        var gift = warehouse(admin, "联调赠品仓");
        receive(sale, "8101", 3);
        receive(gift, "8102", 1);
        seedPayment(sale.get("warehouseCode").asString(), gift.get("warehouseCode").asString());

        assertThat(tasks(sale).get("total").asInt()).isZero();
        Instant beforeRelease = Instant.now().truncatedTo(ChronoUnit.MICROS);
        assertThat(releases.releaseCash(ORDER, PAYMENT)).isTrue();
        Instant afterRelease = Instant.now();
        assertThat(orders.events(ORDER_ID)).singleElement().satisfies(event ->
                assertThat(event.occurredAt().toInstant(ZoneOffset.UTC)).isBetween(beforeRelease, afterRelease));
        assertThat(releases.releaseCash(ORDER, PAYMENT)).isFalse();
        assertThat(orders.find(ORDER).workflowStatus()).isEqualTo(OrderWorkflowStatus.TO_SHIP);
        assertThat(admin.read("trade/orders/" + ORDER).at("/fulfillment/stage").asString()).isEqualTo("NOT_STARTED");
        // 放行已提交。模拟一仓停用导致推送失败，核销仍有效，恢复后只接单一次。
        jdbc.update("UPDATE supply_warehouse SET status='DISABLED' WHERE id=?", gift.get("id").asLong());
        assertThatThrownBy(() -> dispatcher.dispatch(ORDER)).isInstanceOf(BizException.class)
                .hasMessageContaining("默认发货仓");
        assertThat(tasks(sale).get("total").asInt()).isZero();
        assertThat(orders.find(ORDER).workflowStatus()).isEqualTo(OrderWorkflowStatus.TO_SHIP);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt WHERE bank_serial_no=?",
                Integer.class, PAYMENT)).isOne();
        jdbc.update("UPDATE supply_warehouse SET status='ENABLED' WHERE id=?", gift.get("id").asLong());
        assertThat(dispatcher.dispatch(ORDER)).isTrue();
        assertThat(dispatcher.dispatch(ORDER)).isFalse();
        assertThat(admin.read("trade/orders/" + ORDER).at("/fulfillment/stage").asString()).isEqualTo("WAITING_STOCK");
        var missing = tasks(gift).at("/items/0/lines/0");
        assertThat(missing.get("reservedQty").asInt()).isOne();
        assertThat(missing.get("shortageQty").asInt()).isOne();
        assertThat(missing.get("urgentPlanNo").asString()).isNotBlank();
        assertThat(admin.read("stock-plans?source=URGENT&keyword=" + ORDER).at("/items/0/planNo").asString())
                .isEqualTo(missing.get("urgentPlanNo").asString());
        assertThat(admin.read("stock-plans?source=MONTHLY&keyword=" + ORDER).get("total").asInt()).isZero();

        String saleTasks = path(sale) + "/fulfillment-tasks?";
        String giftTasks = path(gift) + "/fulfillment-tasks?";
        String taskNo = tasks(sale).at("/items/0/taskNo").asString();
        assertThat(admin.read(saleTasks + "stage=READY_TO_SHIP&taskNo=" + taskNo).get("total").asInt()).isOne();
        assertThat(admin.read(giftTasks + "stage=READY_TO_SHIP").get("total").asInt()).isZero();
        assertThat(admin.read(giftTasks + "stage=WAITING_STOCK").get("total").asInt()).isOne();
        assertThat(admin.read(giftTasks + "taskNo=" + taskNo).get("total").asInt()).isZero();
        assertThat(admin.get(saleTasks + "stage=UNKNOWN").statusCode()).isEqualTo(400);

        String first = ship(sale, "SALE");
        String unsigned = saleTasks + "stage=PENDING_ACCEPTANCE&shipmentNo=" + first;
        assertThat(admin.read(unsigned).at("/items/0/taskNo").asString()).isEqualTo(taskNo);
        assertThat(admin.read(saleTasks + "keyword=TRACK-SA").get("total").asInt()).isOne();
        assertThat(admin.read(saleTasks + "keyword=" + first).get("total").asInt()).isOne();
        assertThat(admin.read(saleTasks + "shipmentNo=" + first.substring(0, 6)).get("total").asInt()).isZero();
        assertThat(admin.read(giftTasks + "shipmentNo=" + first).get("total").asInt()).isZero();
        assertThat(orders.find(ORDER).workflowStatus()).isEqualTo(OrderWorkflowStatus.PARTIAL_SHIPPED);
        accept(sale, first, "SALE", 3, sequence);
        assertThat(admin.read(unsigned).get("total").asInt()).isZero();
        assertThat(admin.read(saleTasks + "stage=SHIPPED&shipmentNo=" + first).get("total").asInt()).isOne();
        assertThat(orders.find(ORDER).workflowStatus()).isEqualTo(OrderWorkflowStatus.PARTIAL_SHIPPED);
        assertThat(orders.find(ORDER).completedAt()).isNull();
        checkLines(0, 0);

        receive(gift, "8102", 1);
        String last = ship(gift, "GIFT");
        assertThat(last).isNotEqualTo(first);
        assertThat(orders.find(ORDER).workflowStatus()).isEqualTo(OrderWorkflowStatus.SHIPPED);
        checkLines(2, 0);
        accept(gift, last, "GIFT", 2, sequence);
        verify(storage, times(6)).upload(any(), any());
        verify(storage, times(4)).deleteAll(any(), any());
        assertThat(releases.releaseCash(ORDER, PAYMENT)).isFalse();
        assertThat(orders.find(ORDER).workflowStatus()).isEqualTo(OrderWorkflowStatus.COMPLETED);
        assertThat(orders.find(ORDER).completedAt()).isNotNull();
        checkLines(2, 2);
        assertThat(orders.acceptances(ORDER_ID)).extracting(OrderAcceptance::shipmentNo).containsExactly(first, last);
        assertThat(orders.events(ORDER_ID)).extracting(OrderReadEvent::toStatus)
                .containsExactly("TO_SHIP", "PARTIAL_SHIPPED", "PARTIAL_SHIPPED", "SHIPPED", "COMPLETED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt WHERE bank_serial_no=?",
                Integer.class, PAYMENT)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM supply_shipment WHERE order_no=?",
                Integer.class, ORDER)).isEqualTo(2);
    }

    private void checkLines(int giftShipped, int giftAccepted) {
        assertThat(orders.lines(ORDER_ID))
                .extracting(OrderReadLine::itemKind, OrderReadLine::id,
                        OrderReadLine::shippedQty, OrderReadLine::acceptedQty)
                .containsExactlyInAnyOrder(tuple("SALE", LINE_ID, 3, 3),
                        tuple("GIFT", LINE_ID, giftShipped, giftAccepted));
    }

    private static String path(JsonNode warehouse) {
        return "supply/warehouses/" + warehouse.get("id").asString();
    }

    private void receive(JsonNode warehouse, String skuId, int qty) throws Exception {
        admin.write("POST", path(warehouse) + "/receipts", Map.of("requestKey", UUID.randomUUID().toString(),
                "items", List.of(Map.of("skuId", skuId, "inputUnit", "PIECE", "inputQty", qty))), 201);
    }

    private JsonNode tasks(JsonNode warehouse) throws Exception {
        return admin.read(path(warehouse) + "/fulfillment-tasks?keyword=" + ORDER);
    }

    private String ship(JsonNode warehouse, String kind) throws Exception {
        var page = tasks(warehouse);
        assertThat(page.get("total").asInt()).isOne();
        var task = page.at("/items/0");
        assertThat(task.get("canShip").asBoolean()).isTrue();
        assertThat(task.at("/lines/0/itemKind").asString()).isEqualTo(kind);
        String url = path(warehouse) + "/fulfillment-tasks/" + task.get("taskNo").asString() + "/shipments";
        var body = Map.of("requestKey", UUID.randomUUID().toString(), "version", task.get("version").asLong(),
                "carrierName", "联调快递", "trackingNo", "TRACK-" + kind);
        var result = admin.write("POST", url, body, 201);
        assertThat(admin.write("POST", url, body, 201)).isEqualTo(result);
        return result.get("shipmentNo").asString();
    }

    private void accept(JsonNode warehouse, String shipment, String kind, int qty, AtomicLong sequence) throws Exception {
        var task = tasks(warehouse).at("/items/0");
        assertThat(task.get("canAccept").asBoolean()).isTrue();
        String url = path(warehouse) + "/fulfillment-tasks/" + task.get("taskNo").asString() + "/acceptances";
        var png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", png);
        String proof = uploadProof(png.toByteArray());
        var line = Map.of("itemKind", kind, "lineId", Long.toString(LINE_ID), "acceptedQty", qty, "rejectedQty", 0);
        var body = Map.of("requestKey", UUID.randomUUID().toString(), "version", task.get("version").asLong(),
                "shipmentNo", shipment, "acceptedAt", Instant.now().toString(), "proofKeys", List.of(proof),
                "lines", List.of(line));
        // 两仓同号行不得串签，也不能把数量不足、未说明去向的回执当成全签。
        var wrongKind = new HashMap<String, Object>(line);
        wrongKind.put("itemKind", "GIFT".equals(kind) ? "SALE" : "GIFT");
        var unaccounted = new HashMap<String, Object>(line);
        unaccounted.put("acceptedQty", qty - 1);
        var before = orders.lines(ORDER_ID);
        long firstTemporaryId = sequence.get() + 1;
        for (var invalid : List.of(wrongKind, unaccounted)) {
            var malformed = new HashMap<String, Object>(body);
            malformed.put("lines", List.of(invalid));
            admin.write("POST", url, malformed, 400);
            assertThat(tasks(warehouse).at("/items/0/canAccept").asBoolean()).isTrue();
            assertThat(orders.lines(ORDER_ID)).isEqualTo(before);
            assertThat(orders.find(ORDER).completedAt()).isNull();
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM trade_delivery_acceptance WHERE order_no=? AND shipment_no=?
                    """, Integer.class, ORDER, shipment)).isZero();
        }
        var result = admin.write("POST", url, body, 201);
        String storedKey = "dev/acceptance/" + sequence.get() + ".png";
        assertThat(admin.write("POST", url, body, 201)).isEqualTo(result);
        assertThat(tasks(warehouse).at("/items/0/acceptanceNo")).isEqualTo(result.get("acceptanceNo"));
        var legs = admin.read("trade/orders/" + ORDER).at("/logistics/legs");
        assertThat(legs.valueStream().filter(leg -> shipment.equals(leg.get("shipmentNo").asString()))
                .map(leg -> leg.get("acceptanceNo").asString()).toList())
                .containsExactly(result.get("acceptanceNo").asString());
        assertThat(admin.download("supply/evidence/" + proof).body()).isEqualTo(png.toByteArray());
        // 两侧按订单及配送批次对账。交易保存私桶键，员工端凭证仍按所属仓和批次受控读取。
        long shipmentId = jdbc.queryForObject("""
                SELECT s.id FROM supply_shipment s
                JOIN trade_delivery_acceptance a ON a.order_no=s.order_no AND a.shipment_no=s.shipment_no
                JOIN supply_evidence e ON e.biz_id=s.id AND e.warehouse_id=s.warehouse_id
                WHERE s.order_no=? AND s.shipment_no=? AND s.status='ACCEPTED' AND s.deleted=0
                  AND a.acceptance_no=? AND a.accept_mode='STAFF_PROOF' AND a.deleted=0
                  AND a.confirmer_id=e.created_by AND e.biz_type='CUSTOMER_ACCEPTANCE' AND e.file_key=? AND e.deleted=0
                  AND a.proof_keys_json->>'$[0].file_key'=? AND a.proof_keys_json->>'$[0].url'=''
                """, Long.class, ORDER, shipment, result.get("acceptanceNo").asString(), proof, storedKey);
        var owner = new FileStorage.Owner("acceptance", shipmentId);
        // 两次失败均需清理预上传的副本，第三份随合法签收保留。重放不得重复上传。
        verify(storage, times(3)).upload(argThat(upload -> owner.equals(upload.owner())), any());
        verify(storage).deleteAll(owner, List.of(firstTemporaryId));
        verify(storage).deleteAll(owner, List.of(firstTemporaryId + 1));
    }

    private String uploadProof(byte[] png) throws Exception {
        var body = HttpRequest.BodyPublishers.concat(
                HttpRequest.BodyPublishers.ofString("--proof\r\nContent-Disposition: form-data; "
                        + "name=\"file\"; filename=\"sample.png\"\r\nContent-Type: image/png\r\n\r\n"),
                HttpRequest.BodyPublishers.ofByteArray(png),
                HttpRequest.BodyPublishers.ofString("\r\n--proof--\r\n"));
        var request = HttpRequest.newBuilder(uri("supply/evidence"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=proof").POST(body).build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return json.readTree(response.body()).get("key").asString();
    }

    private void seedPayment(String saleWarehouse, String giftWarehouse) {
        jdbc.update("INSERT INTO identity_user(id,user_no,display_name) VALUES (83200,'QA-WH-USER','仓储联调买家')");
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,
                    payable_amount,status,pay_expire_at,current_price_version_no,created_at)
                VALUES (?,?,'PERSONAL','CASH','QA-WH-USER',30,0,30,'PENDING_PAY',
                        UTC_TIMESTAMP(6) + INTERVAL 1 HOUR,1,UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE)
                """, ORDER_ID, ORDER);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,
                    original_amount,discount_rate,adjusted_amount)
                VALUES (83203,?,1,'SYSTEM_QUOTE',30,1,30)
                """, ORDER);
        // 两张成交明细表故意使用相同的行号，只有来源类型能区分实购和赠品。
        jdbc.update("""
                INSERT INTO trade_order_item(id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,
                    sku_spec_snapshot,ordered_qty,unit_price,line_payable_amount,default_warehouse_code)
                VALUES (?,?,'SAL83200','CHECK-GOODS','CHECK-A','验证商品','标准装',3,10,30,?)
                """, LINE_ID, ORDER, saleWarehouse);
        jdbc.update("""
                INSERT INTO trade_order_gift(id,order_no,rule_no,sku_code,gift_name_snapshot,
                    planned_qty,default_warehouse_code)
                VALUES (?,?,'QA-WH-RULE','CHECK-B','验证赠品',2,?)
                """, LINE_ID, ORDER, giftWarehouse);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,receivable_amount)
                VALUES (83204,'AR-QA-WAREHOUSE',?,30)
                """, ORDER);
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,
                    amount,status,paid_at,price_version_no)
                VALUES (83205,'TX-QA-WAREHOUSE',?,'WECHAT',?,30,'SUCCEEDED',UTC_TIMESTAMP(6),1)
                """, ORDER, PAYMENT);
    }
}
