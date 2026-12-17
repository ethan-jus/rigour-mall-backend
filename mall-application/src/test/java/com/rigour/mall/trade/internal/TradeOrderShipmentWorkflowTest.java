package com.rigour.mall.trade.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.AdminHttpTestSupport;
import com.rigour.mall.OrderShipmentFixture;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.trade.api.TradeOrderShipments;
import com.rigour.mall.trade.api.TradeOrderShipments.Shipment;
import com.rigour.mall.trade.api.TradeOrderShipments.ShippedLine;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** 交易出库回写在真实 MySQL 上的同事务、重放与签收快照验证。 */
class TradeOrderShipmentWorkflowTest extends AdminHttpTestSupport {
    private static final Instant AT = Instant.parse("2026-12-16T03:04:05.123456789Z");
    private static final long ACTOR = 560020012345678901L;

    @Autowired TradeOrderShipments shipments;
    @Autowired TradeOrderShipmentMapper mapper;
    @Autowired TransactionTemplate tx;

    @Test
    void itemsAndGiftsShareIdsWithoutSharingCountsAndReplayAfterFinalDispatch() {
        String order = seed(79100, "TO_SHIP");
        var sale = new ShippedLine("SALE", 79100, 3);
        var gift = new ShippedLine("GIFT", 79100, 1);
        var first = new Shipment(order, "SHIP-TEST-ONE", AT, ACTOR, List.of(sale, gift));
        OrderShipmentFixture.save(jdbc, first, "QA-CITY");
        assertThatThrownBy(() -> shipments.recordShipment(first)).isInstanceOf(IllegalTransactionStateException.class);
        write(first);
        check(order, "PARTIAL_SHIPPED", 3, 1, 1);
        tx.executeWithoutResult(status -> {
            assertThat(mapper.recordedAt(order, first.shipmentNo())).isEqualTo(LocalDateTime.parse("2026-12-16T03:04:05.123456"));
            assertThat(mapper.recordedLines(order, first.shipmentNo())).containsExactly(gift, sale);
            assertThat(mapper.recordedLines(order.toLowerCase(), first.shipmentNo())).isEmpty();
            assertThat(mapper.recordedAt(order, "ship-test-one")).isNull();
            assertThat(mapper.recordedLines(order, "ship-test-one")).isEmpty();
            assertThat(mapper.recordedAt("OTHER", first.shipmentNo())).isNull();
        });
        var second = new Shipment(order, "SHIP-TEST-TWO", AT.plusSeconds(60), ACTOR, List.of(gift));
        OrderShipmentFixture.save(jdbc, second, "QA-CITY");
        write(second);
        check(order, "SHIPPED", 3, 2, 2);
        write(new Shipment(order, first.shipmentNo(), AT.minusNanos(789), ACTOR, List.of(gift, sale)));
        write(second);
        check(order, "SHIPPED", 3, 2, 2);
        assertThat(mapper.recordedLines(order, second.shipmentNo())).containsExactly(gift);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_status_log
                WHERE order_no=? AND operator_id=? AND created_by=? AND operator_type='STAFF'
                  AND remark LIKE '%SHIP-TEST-ONE%' AND occurred_at='2026-12-16 03:04:05.123456'
                """, Integer.class, order, ACTOR, ACTOR)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_admin_request
                WHERE request_key=? AND actor_id=0 AND created_by=? AND updated_by=?
                  AND result_json->>'$.actorId'=?
                """, Integer.class, first.shipmentNo(), ACTOR, ACTOR, Long.toString(ACTOR))).isEqualTo(1);

        var reused = ErrorCode.IDEMPOTENCY_KEY_REUSED;
        reject(new Shipment(order, first.shipmentNo(), AT, ACTOR + 1, first.lines()), reused);
        reject(new Shipment(order, first.shipmentNo(), AT.plusNanos(1000), ACTOR, first.lines()), reused);
        reject(new Shipment(order, first.shipmentNo(), AT, ACTOR, List.of(gift)), reused);
        reject(new Shipment(seed(79101, "TO_SHIP"), first.shipmentNo(), AT, ACTOR, first.lines()), reused);
        reject(new Shipment(order, "SHIP-EXTRA", AT, ACTOR, List.of(gift)), ErrorCode.STATE_CONFLICT);
        check(order, "SHIPPED", 3, 2, 2);
    }

    @Test
    void invalidLineOrFailureInCallerRollsBackWholeBatchIncludingReceiptAndStatusLog() {
        String order = seed(79200, "TO_SHIP");
        String waiting = seed(79201, "PENDING_PAY");
        var sale = new ShippedLine("SALE", 79200, 1);
        var other = new ShippedLine("SALE", 79201, 1);
        var batch = "SHIP-ROLLBACK";
        var valid = new Shipment(order, batch, AT, ACTOR, List.of(sale));
        OrderShipmentFixture.save(jdbc, valid, "QA-CITY");
        reject(new Shipment("MISSING-ORDER", batch, AT, ACTOR, List.of(sale)), ErrorCode.STATE_CONFLICT);
        reject(new Shipment(waiting, batch, AT, ACTOR, List.of(other)), ErrorCode.STATE_CONFLICT);
        reject(new Shipment(order, batch, AT, ACTOR, List.of(sale, other)), ErrorCode.STATE_CONFLICT);
        reject(new Shipment(order, batch, AT, ACTOR, List.of(new ShippedLine("SALE", 79200, 4))), ErrorCode.STATE_CONFLICT);
        reject(new Shipment(order, batch, AT, ACTOR, List.of(sale, new ShippedLine("GIFT", 79200, 3))), ErrorCode.STATE_CONFLICT);
        reject(new Shipment(order, batch, AT, ACTOR, List.of(sale, sale)), ErrorCode.INVALID_PARAMETER);
        // 仓配和回传即使一致，赠品也必须属于本单。实购行先写入的数量须一同回滚。
        var foreignGift = new Shipment(order, "SHIP-OTHER-GIFT", AT, ACTOR,
                List.of(sale, new ShippedLine("GIFT", 79201, 1)));
        OrderShipmentFixture.save(jdbc, foreignGift, "QA-CITY");
        reject(foreignGift, ErrorCode.STATE_CONFLICT);
        assertThat(mapper.reservation(foreignGift.shipmentNo())).isNull();
        check(order, "TO_SHIP", 0, 0, 0);
        check(waiting, "PENDING_PAY", 0, 0, 0);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            shipments.recordShipment(valid);
            check(order, "PARTIAL_SHIPPED", 1, 0, 1);
            throw new IllegalStateException("模拟同事务后续操作失败");
        })).isInstanceOf(IllegalStateException.class).hasMessage("模拟同事务后续操作失败");
        check(order, "TO_SHIP", 0, 0, 0);
        check(waiting, "PENDING_PAY", 0, 0, 0);
        assertThat(mapper.reservation(batch)).isNull();
        write(valid);
        check(order, "PARTIAL_SHIPPED", 1, 0, 1);
        var excessive = new Shipment(order, "SHIP-CUMULATIVE", AT, ACTOR,
                List.of(new ShippedLine("SALE", 79200, 3)));
        OrderShipmentFixture.save(jdbc, excessive, "QA-CITY");
        reject(excessive, ErrorCode.STATE_CONFLICT);
        check(order, "PARTIAL_SHIPPED", 1, 0, 1);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void shipsSixtyThenFortyAndNeverCountsAnInvalidOrRepeatedBatch(CapturedOutput output) {
        long lineId = 79500;
        String order = seed(lineId, "TO_SHIP");
        jdbc.update("UPDATE trade_order_item SET ordered_qty=100,default_warehouse_code='QA-CITY' WHERE order_no=?", order);
        jdbc.update("UPDATE trade_order_gift SET deleted=1 WHERE order_no=?", order);
        var first = new Shipment(order, "SHIP001", AT, ACTOR, List.of(new ShippedLine("SALE", lineId, 60)));
        var second = new Shipment(order, "SHIP002", AT.plusSeconds(600), ACTOR, List.of(new ShippedLine("SALE", lineId, 40)));
        OrderShipmentFixture.save(jdbc, first, "QA-CITY");
        OrderShipmentFixture.save(jdbc, second, "QA-CITY");
        write(first);
        check(order, "PARTIAL_SHIPPED", 60, 0, 1);
        write(first);
        check(order, "PARTIAL_SHIPPED", 60, 0, 1);
        reject(new Shipment(order, "SHIP001", AT, ACTOR, List.of(new ShippedLine("SALE", lineId, 40))),
                ErrorCode.IDEMPOTENCY_KEY_REUSED);
        reject(new Shipment(order, "SHIP002", second.shippedAt(), ACTOR, List.of(new ShippedLine("SALE", lineId, 41))),
                ErrorCode.STATE_CONFLICT);
        check(order, "PARTIAL_SHIPPED", 60, 0, 1);
        assertThat(mapper.reservation("SHIP002")).isNull();
        write(second);
        write(first);
        write(second);
        check(order, "SHIPPED", 100, 0, 2);
        var log = output.getAll().lines().filter(line -> line.contains("recordShipment ") && line.contains(order)).toList();
        assertThat(log).anyMatch(line -> line.contains("SHIP001") && line.contains("未重复累计"))
                .anyMatch(line -> line.contains("SHIP001") && line.contains("SALE#79500 实发=60"))
                .anyMatch(line -> line.contains("SHIP002") && line.contains("SALE#79500 实发=40"))
                .anyMatch(line -> line.contains("SHIP002") && line.contains("STATE_CONFLICT"))
                .anyMatch(line -> line.contains("SHIP002") && line.contains("结果=回滚"))
                .anyMatch(line -> line.contains("SHIP002") && line.contains("结果=提交") && line.contains("总耗时毫秒="));
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(from_status,'>',to_status) FROM trade_order_status_log
                WHERE order_no=? ORDER BY occurred_at,id
                """, String.class, order)).containsExactly("TO_SHIP>PARTIAL_SHIPPED", "PARTIAL_SHIPPED>SHIPPED");
        assertThat(jdbc.queryForObject("SELECT completed_at FROM trade_order WHERE order_no=?",
                LocalDateTime.class, order)).isNull();
    }

    @Test
    void cityWarehouseCanDispatchBeforeHeadOfficeWithoutConsumingItsGift() {
        String order = seed(79400, "TO_SHIP");
        jdbc.update("UPDATE trade_order_item SET default_warehouse_code='QA-CITY' WHERE order_no=?", order);
        jdbc.update("UPDATE trade_order_gift SET default_warehouse_code='QA-HQ' WHERE order_no=?", order);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,default_warehouse_code,
                    spu_name_snapshot,sku_spec_snapshot,ordered_qty,shipped_qty,accepted_qty,unit_price,line_payable_amount)
                VALUES (79401,?,'SAL79401','QA-PRODUCT','QA-SKU-2','QA-CITY','实购测试用球','蓝色',2,0,0,10,20),
                       (79402,?,'SAL79402','QA-CLOTH','QA-SKU-3','QA-HQ','实购测试台呢','绿色',1,0,0,20,20)
                """, order, order);
        var city = new Shipment(order, "SHIP-QA-CITY", AT, ACTOR,
                List.of(new ShippedLine("SALE", 79400, 3), new ShippedLine("SALE", 79401, 2)));
        var hq = new Shipment(order, "SHIP-QA-HQ", AT.plusSeconds(300), ACTOR + 1,
                List.of(new ShippedLine("SALE", 79402, 1), new ShippedLine("GIFT", 79400, 2)));
        OrderShipmentFixture.save(jdbc, city, "QA-CITY");
        OrderShipmentFixture.save(jdbc, hq, "QA-HQ");
        write(city);
        check(order, "PARTIAL_SHIPPED", 5, 0, 1);
        assertThat(jdbc.queryForObject("SELECT shipped_qty FROM trade_order_item WHERE id=79402", Integer.class)).isZero();
        write(hq);
        write(city);
        check(order, "SHIPPED", 6, 2, 2);
        assertThat(mapper.recordedLines(order, city.shipmentNo())).containsExactlyElementsOf(city.lines());
        assertThat(mapper.recordedLines(order, hq.shipmentNo())).containsExactlyInAnyOrderElementsOf(hq.lines());
    }

    @Test
    void requiresCustomerShipmentAndPinsActualWarehouseAndTaskAcrossRetries() {
        String order = seed(79600, "TO_SHIP");
        jdbc.update("UPDATE trade_order_item SET default_warehouse_code='QA-HQ' WHERE order_no=?", order);
        var batch = new Shipment(order, "SHIP-TRANSFER", AT, ACTOR, List.of(new ShippedLine("SALE", 79600, 1)));
        var conflict = ErrorCode.STATE_CONFLICT;
        reject(batch, conflict);
        var id = OrderShipmentFixture.save(jdbc, batch, "QA-ACTUAL-CITY");
        jdbc.update("UPDATE supply_fulfillment_task SET order_no='OTHER' WHERE id=?", id);
        reject(batch, conflict);
        jdbc.update("UPDATE supply_fulfillment_task SET order_no=?,status='CANCELLED' WHERE id=?", order, id);
        reject(batch, conflict);
        jdbc.update("UPDATE supply_fulfillment_task SET status='SHIPPED',warehouse_id=0 WHERE id=?", id);
        reject(batch, conflict);
        jdbc.update("UPDATE supply_fulfillment_task SET warehouse_id=? WHERE id=?", id, id);
        jdbc.update("UPDATE supply_shipment SET deleted=1 WHERE id=?", id);
        reject(batch, conflict);
        check(order, "TO_SHIP", 0, 0, 0);
        assertThat(mapper.reservation(batch.shipmentNo())).isNull();

        // 允许调拨后由实际城市仓发给客户，不能用下单默认总部仓替代实发仓。
        jdbc.update("UPDATE supply_shipment SET deleted=0 WHERE id=?", id);
        write(batch);
        var receipt = mapper.reservation(batch.shipmentNo());
        assertThat(receipt.warehouseCode()).isEqualTo("QA-ACTUAL-CITY");
        assertThat(receipt.taskNo()).isEqualTo("TASK-" + id);
        jdbc.update("UPDATE supply_fulfillment_task SET task_no='TASK-SWAPPED' WHERE id=?", id);
        reject(batch, ErrorCode.IDEMPOTENCY_KEY_REUSED);
        jdbc.update("UPDATE supply_fulfillment_task SET task_no=? WHERE id=?", receipt.taskNo(), id);
        jdbc.update("UPDATE supply_warehouse SET warehouse_code='QA-SWAPPED' WHERE id=?", id);
        reject(batch, ErrorCode.IDEMPOTENCY_KEY_REUSED);
        jdbc.update("UPDATE supply_shipment SET deleted=1 WHERE id=?", id);
        reject(batch, conflict);
        check(order, "PARTIAL_SHIPPED", 1, 0, 1);

        // 无任务与仓库快照的历史回执不补造数据，只接受原请求完全相同的重放。
        jdbc.update("""
                UPDATE trade_order_admin_request SET result_json=JSON_REMOVE(result_json,'$.taskNo','$.warehouseCode')
                WHERE actor_id=0 AND action_code='RECORD_SHIPMENT' AND request_key=?
                """, batch.shipmentNo());
        write(batch);
        reject(new Shipment(order, batch.shipmentNo(), AT, ACTOR + 1, batch.lines()), ErrorCode.IDEMPOTENCY_KEY_REUSED);
        check(order, "PARTIAL_SHIPPED", 1, 0, 1);
    }

    @Test
    void pendingFulfillmentBlocksNewShipmentsButNotExistingReceipts() {
        String order = seed(79700, "TO_SHIP");
        var first = new Shipment(order, "SHIP-QUEUE-ONE", AT, ACTOR, List.of(new ShippedLine("SALE", 79700, 1)));
        var second = new Shipment(order, "SHIP-QUEUE-TWO", AT, ACTOR, List.of(new ShippedLine("SALE", 79700, 2)));
        OrderShipmentFixture.save(jdbc, first, "QA-CITY");
        OrderShipmentFixture.save(jdbc, second, "QA-CITY");
        jdbc.update("""
                INSERT INTO trade_order_admin_request (id,actor_id,action_code,request_key,request_hash,created_by,updated_by)
                VALUES (79700,0,'CREATE_FULFILLMENT',?,SHA2(CONCAT('release-',?),256),0,0)
                """, order, order);
        reject(first, ErrorCode.STATE_CONFLICT);
        assertThat(mapper.reservation(first.shipmentNo())).isNull();
        check(order, "TO_SHIP", 0, 0, 0);
        jdbc.update("UPDATE trade_order_admin_request SET result_json=JSON_QUOTE('READY_TO_SHIP') WHERE id=79700");
        write(first);
        check(order, "PARTIAL_SHIPPED", 1, 0, 1);
        jdbc.update("UPDATE trade_order_admin_request SET result_json=NULL WHERE id=79700");
        write(first);
        reject(second, ErrorCode.STATE_CONFLICT);
        check(order, "PARTIAL_SHIPPED", 1, 0, 1);
        jdbc.update("UPDATE trade_order_admin_request SET result_json=JSON_QUOTE('READY_TO_SHIP') WHERE id=79700");
        write(second);
        check(order, "PARTIAL_SHIPPED", 3, 0, 2);
    }

    @Test
    void matchesBatchTimeAndAggregatesDeliveryRowsOnlyWithinEachSource() {
        String order = seed(79800, "TO_SHIP");
        var sale = new ShippedLine("SALE", 79800, 2);
        var gift = new ShippedLine("GIFT", 79800, 1);
        var batch = new Shipment(order, "SHIP-DETAIL", AT, ACTOR, List.of(sale, gift));
        long id = OrderShipmentFixture.save(jdbc, batch, "QA-CITY");
        var next = new Shipment(order, "SHIP-DETAIL-NEXT", AT.plusSeconds(60), ACTOR, List.of(gift));
        OrderShipmentFixture.save(jdbc, next, "QA-HQ");
        jdbc.update("UPDATE supply_shipment_item SET shipped_qty=1 WHERE shipment_id=? AND is_gift=0", id);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id,shipment_id,order_item_id,sku_id,is_gift,shipped_qty,deleted)
                VALUES (79801,?,79800,1,0,1,0),(79804,?,79800,1,0,1,1)
                """, id, id);
        var conflict = ErrorCode.STATE_CONFLICT;
        reject(new Shipment(order, batch.shipmentNo(), AT.plusNanos(1000), ACTOR, batch.lines()), conflict);
        reject(new Shipment(order, batch.shipmentNo(), AT, ACTOR,
                List.of(new ShippedLine("SALE", 79800, 3), gift)), conflict);
        reject(new Shipment(order, batch.shipmentNo(), AT, ACTOR, List.of(sale)), conflict);
        reject(new Shipment(order, batch.shipmentNo(), AT, ACTOR, List.of(gift)), conflict);
        reject(new Shipment(order, batch.shipmentNo(), AT, ACTOR,
                List.of(sale, new ShippedLine("GIFT", 79800, 2))), conflict);
        jdbc.update("UPDATE supply_shipment_item SET order_item_id=79888 WHERE id=79801");
        reject(batch, conflict);
        jdbc.update("UPDATE supply_shipment_item SET order_item_id=NULL WHERE id=79801");
        reject(batch, conflict);
        jdbc.update("UPDATE supply_shipment_item SET order_item_id=79800 WHERE id=79801");
        check(order, "TO_SHIP", 0, 0, 0);
        assertThat(mapper.reservation(batch.shipmentNo())).isNull();
        write(batch);
        write(batch);
        check(order, "PARTIAL_SHIPPED", 2, 1, 1);
        write(next);
        check(order, "PARTIAL_SHIPPED", 2, 2, 2);
    }

    @Test
    void equalGiftTotalsCannotHideSwappedMissingOrExtraSources() {
        String order = seed(79900, "TO_SHIP");
        // 同 SKU、不同赠品行，实购与第一条赠品还共用数字 ID。错行数量均在各行上限内。
        jdbc.update("UPDATE trade_order_gift SET planned_qty=4 WHERE order_no=?", order);
        jdbc.update("""
                INSERT INTO trade_order_gift (id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,delivered_qty)
                VALUES (79901,?,'QA-GIFT-2','QA-GIFT-SKU','测试赠品',4,0),
                       (79902,?,'QA-GIFT-3','QA-GIFT-SKU','测试赠品',1,0)
                """, order, order);
        var sale = new ShippedLine("SALE", 79900, 3);
        var one = new ShippedLine("GIFT", 79900, 1);
        var three = new ShippedLine("GIFT", 79901, 3);
        var first = new Shipment(order, "SHIP-GIFT-ROWS", AT, ACTOR, List.of(sale, one, three));
        long id = OrderShipmentFixture.save(jdbc, first, "QA-CITY");
        // 第二条赠品拆成两条有效配送明细，已删除行不能参与汇总。
        jdbc.update("UPDATE supply_shipment_item SET shipped_qty=2 WHERE shipment_id=? AND order_gift_id=79901", id);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id,shipment_id,order_gift_id,sku_id,is_gift,shipped_qty,deleted)
                VALUES (79901,?,79901,2,1,1,0),(79902,?,79902,2,1,1,1)
                """, id, id);
        var swapped = new Shipment(order, first.shipmentNo(), AT, ACTOR,
                List.of(sale, new ShippedLine("GIFT", 79900, 3), new ShippedLine("GIFT", 79901, 1)));
        reject(swapped, ErrorCode.STATE_CONFLICT);
        reject(new Shipment(order, first.shipmentNo(), AT, ACTOR,
                List.of(sale, new ShippedLine("GIFT", 79900, 4))), ErrorCode.STATE_CONFLICT);
        reject(new Shipment(order, first.shipmentNo(), AT, ACTOR,
                List.of(sale, one, new ShippedLine("GIFT", 79901, 2), new ShippedLine("GIFT", 79902, 1))),
                ErrorCode.STATE_CONFLICT);
        check(order, "TO_SHIP", 0, 0, 0);
        assertThat(mapper.reservation(first.shipmentNo())).isNull();
        assertThat(mapper.recordedLines(order, first.shipmentNo())).isEmpty();

        write(first);
        write(new Shipment(order, first.shipmentNo(), AT, ACTOR, List.of(three, sale, one)));
        reject(swapped, ErrorCode.IDEMPOTENCY_KEY_REUSED);
        check(order, "PARTIAL_SHIPPED", 3, 4, 1);
        assertThat(jdbc.queryForList("SELECT delivered_qty FROM trade_order_gift WHERE order_no=? ORDER BY id",
                Integer.class, order)).containsExactly(1, 3, 0);
        assertThat(mapper.recordedLines(order, first.shipmentNo())).containsExactly(one, three, sale);
        var rest = new Shipment(order, "SHIP-GIFT-REST", AT.plusSeconds(60), ACTOR,
                List.of(new ShippedLine("GIFT", 79900, 3), new ShippedLine("GIFT", 79901, 1),
                        new ShippedLine("GIFT", 79902, 1)));
        OrderShipmentFixture.save(jdbc, rest, "QA-HQ");
        write(rest);
        write(first);
        check(order, "SHIPPED", 3, 9, 2);
        assertThat(jdbc.queryForList("SELECT delivered_qty FROM trade_order_gift WHERE order_no=? ORDER BY id",
                Integer.class, order)).containsExactly(4, 4, 1);
    }

    @Test
    void newGiftBatchRequiresActiveDeliveryRowsAndUnambiguousGiftSource() {
        String order = seed(79950, "TO_SHIP");
        var batch = new Shipment(order, "SHIP-GIFT-SOURCE", AT, ACTOR, List.of(new ShippedLine("GIFT", 79950, 1)));
        long id = OrderShipmentFixture.save(jdbc, batch, "QA-CITY");
        jdbc.update("UPDATE supply_shipment_item SET deleted=1 WHERE shipment_id=?", id);
        reject(batch, ErrorCode.STATE_CONFLICT);
        jdbc.update("UPDATE supply_shipment_item SET deleted=0,order_gift_id=NULL WHERE shipment_id=?", id);
        reject(batch, ErrorCode.STATE_CONFLICT);
        jdbc.update("UPDATE supply_shipment_item SET order_item_id=79950 WHERE shipment_id=?", id);
        reject(batch, ErrorCode.STATE_CONFLICT);
        jdbc.update("UPDATE supply_shipment_item SET order_gift_id=79950 WHERE shipment_id=?", id);
        reject(batch, ErrorCode.STATE_CONFLICT);
        jdbc.update("UPDATE supply_shipment_item SET order_item_id=NULL,is_gift=0 WHERE shipment_id=?", id);
        reject(batch, ErrorCode.STATE_CONFLICT);
        jdbc.update("UPDATE supply_shipment_item SET is_gift=2 WHERE shipment_id=?", id);
        reject(batch, ErrorCode.STATE_CONFLICT);
        jdbc.update("UPDATE supply_shipment_item SET is_gift=1,order_gift_id=79951 WHERE shipment_id=?", id);
        reject(batch, ErrorCode.STATE_CONFLICT);
        check(order, "TO_SHIP", 0, 0, 0);
        assertThat(mapper.reservation(batch.shipmentNo())).isNull();

        jdbc.update("UPDATE supply_shipment_item SET order_gift_id=79950 WHERE shipment_id=?", id);
        write(batch);
        // 历史回执按首次快照重放，不能因旧配送明细缺来源重复累计。
        jdbc.update("UPDATE supply_shipment_item SET order_gift_id=NULL WHERE shipment_id=?", id);
        write(batch);
        check(order, "PARTIAL_SHIPPED", 0, 1, 1);
    }

    @Test
    void concurrentDuplicateIsOneWrite() throws Exception {
        String order = seed(79300, "TO_SHIP");
        var shipment = new Shipment(order, "SHIP-CONCURRENT", AT, ACTOR, List.of(new ShippedLine("SALE", 79300, 1)));
        OrderShipmentFixture.save(jdbc, shipment, "QA-CITY");
        var ready = new CountDownLatch(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var writes = java.util.stream.IntStream.range(0, 2).mapToObj(i -> pool.submit(() -> {
                ready.countDown();
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                write(shipment);
                return i;
            })).toList();
            for (var write : writes) {
                write.get(15, TimeUnit.SECONDS);
            }
        }
        check(order, "PARTIAL_SHIPPED", 1, 0, 1);
    }

    private String seed(long id, String state) {
        String order = "QA-SHIP-" + id;
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,
                                         payable_amount,status,created_at)
                VALUES (?,?,'PERSONAL','CASH','QA-SHIP-USER',30,0,30,?,'2026-12-16 02:00:00')
                """, id, order, state);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,
                                              sku_spec_snapshot,ordered_qty,shipped_qty,accepted_qty,unit_price,line_payable_amount)
                VALUES (?,?,'SAL79100','QA-PRODUCT','QA-SKU','实购测试用球','绿色',3,0,0,10,30)
                """, id, order);
        jdbc.update("""
                INSERT INTO trade_order_gift (id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,delivered_qty)
                VALUES (?,?,'QA-GIFT-RULE','QA-GIFT-SKU','测试赠品',2,0)
                """, id, order);
        return order;
    }

    private void write(Shipment shipment) {
        tx.executeWithoutResult(status -> shipments.recordShipment(shipment));
    }

    private void reject(Shipment shipment, ErrorCode expected) {
        assertThatThrownBy(() -> write(shipment)).isInstanceOfSatisfying(BizException.class,
                ex -> assertThat(ex.errorCode()).isEqualTo(expected));
    }

    private void check(String order, String status, int sold, int gifts, int logs) {
        assertThat(jdbc.queryForObject("SELECT status FROM trade_order WHERE order_no=?", String.class, order)).isEqualTo(status);
        assertThat(jdbc.queryForObject("SELECT version FROM trade_order WHERE order_no=?", Integer.class, order)).isEqualTo(1 + logs);
        assertThat(jdbc.queryForObject("SELECT SUM(shipped_qty) FROM trade_order_item WHERE order_no=?", Integer.class, order)).isEqualTo(sold);
        assertThat(jdbc.queryForObject("SELECT SUM(delivered_qty) FROM trade_order_gift WHERE order_no=?", Integer.class, order)).isEqualTo(gifts);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order_status_log WHERE order_no=?", Integer.class, order)).isEqualTo(logs);
    }
}
