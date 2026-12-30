package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.supply.api.EvidenceStore;
import com.rigour.mall.trade.api.TradeOrderAcceptances;
import com.rigour.mall.trade.api.TradeOrderAcceptances.Acceptance;
import com.rigour.mall.trade.api.TradeOrderAcceptances.AcceptedLine;
import com.rigour.mall.trade.api.TradeOrderAcceptances.Mode;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderShipments;
import com.rigour.mall.trade.api.TradeOrderShipments.Shipment;
import com.rigour.mall.trade.api.TradeOrderShipments.ShippedLine;
import com.rigour.mall.usecase.trade.MiniMemberOrders;
import com.rigour.mall.usecase.trade.MiniOrderSignatures;
import com.rigour.mall.usecase.trade.OrderFulfillmentDispatcher;
import com.rigour.mall.usecase.trade.OrderFulfillmentRelease;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/** 单仓单任务、同 SKU 实购与赠品。模拟分批出库凭据和承运商回执，订单与财务走实际用例。 */
@TestPropertySource(properties = "mall.trade.fulfillment.cron=-")
class OrderSplitDeliveryWorkflowTest extends AdminHttpTestSupport {
    @Autowired OrderFulfillmentRelease release;
    @Autowired OrderFulfillmentDispatcher dispatcher;
    @Autowired TradeOrderAdministration administration;
    @Autowired TradeOrderShipments shipments;
    @Autowired TradeOrderAcceptances receipts;
    @Autowired MiniOrderSignatures signatures;
    @Autowired MiniMemberOrders orders;
    @Autowired TransactionTemplate tx;
    @Autowired EvidenceStore evidence;
    @MockitoBean FileStorage storage;
    private final Browser admin = new Browser();

    @Test
    void staffCanSignTwoBatchesOfOneTaskWithoutCountingTheFirstTwice() throws Exception {
        long id = 88708;
        String no = prepare(id);
        var first = ship(id, no, false);
        var last = ship(id, no, true);
        long warehouse = jdbc.queryForObject("SELECT warehouse_id FROM supply_fulfillment_task WHERE order_no=?",
                Long.class, no);
        long actor = jdbc.queryForObject("SELECT id FROM iam_account WHERE username='developer'", Long.class);
        String path = "supply/warehouses/" + warehouse + "/fulfillment-tasks";
        var files = new AtomicLong(887080);
        when(storage.upload(any(), any())).thenAnswer(call -> {
            long file = files.incrementAndGet();
            return new FileStorage.Metadata(file, FileStorage.Bucket.PRIVATE, "dev/acceptance/" + file + ".png",
                    "凭证.png", "image/png", 1, "mock", FileStorage.Uploader.STAFF, actor, Instant.now());
        });
        for (var batch : List.of(first, last)) {
            var task = admin.read(path + "?shipmentNo=" + batch.shipmentNo()).at("/items/0");
            var counts = batch.lines().stream().map(l -> Map.of("itemKind", l.itemKind(), "lineId", Long.toString(id),
                    "acceptedQty", l.shippedQty(), "rejectedQty", 0)).toList();
            String proof = evidence.upload(actor, "image/png", new byte[]{1});
            var form = Map.of("requestKey", "staff-" + batch.shipmentNo(), "version", task.get("version").asLong(),
                    "shipmentNo", batch.shipmentNo(), "acceptedAt", Instant.now().toString(), "lines", counts,
                    "proofKeys", List.of(proof));
            String url = path + "/" + task.get("taskNo").asString() + "/acceptances";
            if (batch == last) {
                // 累计仍是 100，但仓储批次与交易冻结的 60 + 40 不符，员工不能把差额登记为短收。
                jdbc.update("UPDATE supply_shipment_item SET shipped_qty=61 WHERE id=?", (id * 10 + 1) * 10);
                jdbc.update("UPDATE supply_shipment_item SET shipped_qty=39 WHERE id=?", (id * 10 + 2) * 10);
                var stale = new HashMap<String, Object>(form);
                stale.put("lines", List.of(Map.of("itemKind", "SALE", "lineId", Long.toString(id),
                        "acceptedQty", 39, "rejectedQty", 0), counts.getLast()));
                admin.write("POST", url, stale, 409);
                assertThat(jdbc.queryForObject("SELECT status FROM supply_shipment WHERE shipment_no=?",
                        String.class, last.shipmentNo())).isEqualTo("SHIPPED");
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_delivery_acceptance WHERE order_no=?",
                        Integer.class, no)).isOne();
                assertThat(jdbc.queryForObject("SELECT biz_id FROM supply_evidence WHERE file_key=?",
                        Long.class, proof)).isNull();
                jdbc.update("UPDATE supply_shipment_item SET shipped_qty=60 WHERE id=?", (id * 10 + 1) * 10);
                jdbc.update("UPDATE supply_shipment_item SET shipped_qty=40 WHERE id=?", (id * 10 + 2) * 10);
            }
            var result = admin.write("POST", url, form, 201);
            assertThat(admin.write("POST", url, form, 201)).isEqualTo(result);
            var detail = orders.detail(id, no);
            assertThat(detail.order().orderStatus().name()).isEqualTo(batch == first ? "PENDING_SIGN" : "COMPLETED");
            assertThat(detail.items()).extracting(line -> line.itemKind() + ":" + line.acceptedQty())
                    .containsExactlyInAnyOrder(batch == first ? "SALE:60" : "SALE:100", batch == first ? "GIFT:0" : "GIFT:1");
        }
    }

    @Test
    void outstandingDispatchWithExistingTaskRequiresOriginalCodeAndDoesNotDuplicatePlans() throws Exception {
        String no = prepare(88707);
        String code = jdbc.queryForObject("SELECT default_warehouse_code FROM trade_order_gift WHERE order_no=?",
                String.class, no);
        // 隔离构造接单回执丢失、赠品仓码缺失的历史冲突。待推只能等待原据核实，不得按当前策略重派。
        jdbc.update("UPDATE trade_order_admin_request SET result_json=NULL WHERE action_code='CREATE_FULFILLMENT' AND request_key=?", no);
        jdbc.update("UPDATE trade_order_gift SET default_warehouse_code=NULL WHERE order_no=?", no);
        assertThatThrownBy(() -> dispatcher.dispatch(no)).isInstanceOf(BizException.class).hasMessageContaining("已有仓储记录");
        assertThat(jdbc.queryForObject("SELECT default_warehouse_code FROM trade_order_gift WHERE order_no=?",
                String.class, no)).isNull();
        // 按原始测试凭据恢复仓码后仍重放原键，仅补回订单侧接单结果。
        jdbc.update("UPDATE trade_order_gift SET default_warehouse_code=? WHERE order_no=?", code, no);
        assertThat(dispatcher.dispatch(no)).isTrue();
        assertThat(dispatcher.dispatch(no)).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM supply_fulfillment_task WHERE order_no=?",
                Integer.class, no)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(l.urgent_plan_id) FROM supply_fulfillment_task t
                JOIN supply_fulfillment_line l ON l.task_id=t.id WHERE t.order_no=?
                """, Integer.class, no)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt WHERE bank_serial_no='WX88707'",
                Integer.class)).isOne();
    }

    @ParameterizedTest(name = "尾批实签{1}拒收{2}，赠品实签{3}拒收{4}")
    @CsvSource({
            "88701,40, 0,1,0",
            "88702,38, 0,1,0",
            "88703, 0,40,1,0",
            "88704,40, 0,0,0",
            "88705,38, 1,0,1",
            "88706, 0, 0,0,0"
    })
    void splitShipmentKeepsOriginalPaymentAndCompletesOnlyOnFullAcceptance(
            long id, int accepted, int refused, int giftAccepted, int giftRefused) throws Exception {
        String no = prepare(id);
        var first = ship(id, no, false);
        var partial = orders.detail(id, no);
        assertThat(partial.order().orderStatus().name()).isEqualTo("PARTIAL_OUTBOUND");
        assertThat(partial.canRemind()).isTrue();
        assertThat(partial.canApplyInvoice()).isFalse();
        assertThat(admin.read("trade/orders/" + no).at("/fulfillment/stage").asString()).isEqualTo("PARTIAL_SHIPPED");
        // 催发登记与仓库读取是不同事实。同键重放不重复登记，旧页异键不允许再催。
        long version = partial.order().version();
        orders.act(id, no, version, "remind-" + id, false);
        orders.act(id, no, version, "remind-" + id, false);
        assertThatThrownBy(() -> orders.act(id, no, version, "stale-" + id, false)).isInstanceOf(BizException.class);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_status_log WHERE order_no=? AND remark='下单人提醒发货'
                """, Integer.class, no)).isOne();
        long signVersion = orders.detail(id, no).order().version();
        var firstReceipt = List.of(new AcceptedLine("SALE", id, 60, 0));
        signatures.accept(id, no, first.shipmentNo(), signVersion, "first-" + id, firstReceipt);
        signatures.accept(id, no, first.shipmentNo(), signVersion, "first-" + id, firstReceipt);

        var last = ship(id, no, true);
        var waiting = orders.detail(id, no);
        assertThat(waiting.canRemind()).isFalse();
        assertThat(waiting.logistics()).hasSize(2).filteredOn(batch -> batch.canAccept()).hasSize(1);
        assertThatThrownBy(() -> signatures.accept(id, no, last.shipmentNo(), waiting.order().version(),
                "omit-gift-" + id, List.of(new AcceptedLine("SALE", id, 40, 0))))
                .isInstanceOf(BizException.class).hasMessageContaining("商品和赠品");
        var receipt = new Acceptance(no, last.shipmentNo(), "QS" + id, Mode.LOGISTICS, null, Instant.now(), null,
                List.of(new AcceptedLine("SALE", id, accepted, refused), new AcceptedLine("GIFT", id, giftAccepted, giftRefused)));
        tx.executeWithoutResult(status -> {
            administration.lockOrder(no);
            assertThat(receipts.recordAcceptance(receipt)).isTrue();
        });
        tx.executeWithoutResult(status -> {
            administration.lockOrder(no);
            shipments.recordShipment(first);
            shipments.recordShipment(last);
            assertThat(receipts.recordAcceptance(receipt)).isFalse();
        });

        boolean complete = accepted == 40 && giftAccepted == 1;
        if (!complete) {
            // 未获异常单批准时不能拿普通第三批冒充补发，仓配记录和订单防重记录必须一起回滚。
            var replacement = new Shipment(no, "PS" + id + "3", Instant.now(), first.actorId(),
                    List.of(accepted < 40 ? new ShippedLine("SALE", id, 40 - accepted) : new ShippedLine("GIFT", id, 1)));
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                administration.lockOrder(no);
                OrderShipmentFixture.save(jdbc, replacement, "QA-REPLACEMENT");
                shipments.recordShipment(replacement);
            })).isInstanceOf(BizException.class).hasMessageContaining("当前订单状态不允许出库");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM supply_shipment WHERE order_no=?",
                    Integer.class, no)).isEqualTo(2);
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM trade_order_admin_request WHERE action_code='RECORD_SHIPMENT' AND request_key=?
                    """, Integer.class, replacement.shipmentNo())).isZero();
        }
        var result = orders.detail(id, no);
        assertThat(result.order().orderStatus().name()).isEqualTo(complete ? "COMPLETED" : "PENDING_SIGN");
        assertThat(result.order().paymentStatus().name()).isEqualTo("PAID");
        assertThat(result.financeConfirmed()).isTrue();
        assertThat(result.canApplyInvoice()).isEqualTo(complete);
        assertThat(result.logistics()).noneMatch(batch -> batch.canAccept());
        assertThat(result.items()).extracting(line -> line.itemKind() + ":" + line.shippedQty() + ":" + line.acceptedQty())
                .containsExactlyInAnyOrder("SALE:100:" + (60 + accepted), "GIFT:1:" + giftAccepted);
        var backOffice = admin.read("trade/orders/" + no);
        assertThat(backOffice.at("/order/orderStatus").asString()).isEqualTo(result.order().orderStatus().name());
        assertThat(backOffice.at("/fulfillment/stage").asString()).isEqualTo("SHIPPED");
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(i.item_kind,':',i.accepted_qty,':',i.rejected_qty,':',i.short_qty)
                FROM trade_delivery_acceptance_item i JOIN trade_delivery_acceptance a
                    ON a.acceptance_no=i.acceptance_no AND a.id=i.acceptance_id
                WHERE a.order_no=? AND a.shipment_no=?
                """, String.class, no, last.shipmentNo())).containsExactlyInAnyOrder(
                "SALE:" + accepted + ":" + refused + ":" + (40 - accepted - refused),
                "GIFT:" + giftAccepted + ":" + giftRefused + ":" + (1 - giftAccepted - giftRefused));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order o JOIN finance_receivable r ON r.order_no=o.order_no
                JOIN trade_order_item i ON i.order_no=o.order_no
                WHERE o.order_no=? AND o.status=? AND i.shipped_qty=100 AND i.accepted_qty=?
                  AND r.status='PAID' AND r.received_amount=100 AND o.payable_amount=100
                  AND NOT EXISTS (SELECT 1 FROM finance_refund_txn f WHERE f.order_no=o.order_no)
                """, Integer.class, no, complete ? "COMPLETED" : "SHIPPED", 60 + accepted)).isOne();
    }

    private String prepare(long id) throws Exception {
        admin.login("developer", BOOTSTRAP, 200);
        String code = warehouse(admin, "分批仓" + id).get("warehouseCode").asString();
        String no = "DD" + id;
        String user = "BUYER" + id;
        jdbc.update("INSERT INTO identity_user(id,user_no,display_name) VALUES (?,?,'模拟买家')", id, user);
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,
                    payable_amount,status,pay_expire_at,current_price_version_no,created_at)
                VALUES (?,?,'PERSONAL','CASH',?,100,0,100,'PENDING_PAY',
                        UTC_TIMESTAMP(6)+INTERVAL 1 HOUR,1,UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE)
                """, id, no, user);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (?,?,1,'SYSTEM_QUOTE',100,1,100)
                """, id, no);
        jdbc.update("""
                INSERT INTO trade_order_item(id,order_no,sale_product_no,product_code,sku_code,default_warehouse_code,
                    spu_name_snapshot,sku_spec_snapshot,ordered_qty,unit_price,sale_quantity,line_payable_amount)
                VALUES (?,?,'ZS41001','CHECK-GOODS','CHECK-A',?,'商品','标准装',100,1,100,100)
                """, id, no, code);
        jdbc.update("""
                INSERT INTO trade_order_gift(id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,default_warehouse_code)
                VALUES (?,?,?,'CHECK-A','同款赠品',1,?)
                """, id, no, "ZP" + id, code);
        jdbc.update("INSERT INTO finance_receivable(id,receivable_no,order_no,receivable_amount) VALUES (?,?,?,100)",
                id, "AR" + id, no);
        // 成功样本的到账在创建后、核验前，避免容器校时时把正常款项变成未来流水。
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                VALUES (?,?,?,'WECHAT',?,100,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 20 SECOND,1)
                """, id, "ZF" + id, no, "WX" + id);
        assertThat(release.releaseCash(no, "WX" + id)).isTrue();
        assertThat(dispatcher.dispatch(no)).isTrue();
        assertThat(dispatcher.dispatch(no)).isFalse();
        return no;
    }

    // 仓管入口尚不支持同仓分批。只在测试库模拟同一任务下两批独立的仓储单据，不替订单写数量或状态。
    private Shipment ship(long id, String no, boolean last) {
        long batch = id * 10 + (last ? 2 : 1);
        var lines = last ? List.of(new ShippedLine("SALE", id, 40), new ShippedLine("GIFT", id, 1))
                : List.of(new ShippedLine("SALE", id, 60));
        var at = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var shipment = new Shipment(no, "PS" + batch, at, 560020012345678901L, lines);
        tx.executeWithoutResult(status -> {
            administration.lockOrder(no);
            assertThat(jdbc.update("""
                    INSERT INTO supply_shipment(id,shipment_no,task_id,order_no,warehouse_id,shipped_at)
                    SELECT ?,?,id,order_no,warehouse_id,? FROM supply_fulfillment_task WHERE order_no=?
                    """, batch, shipment.shipmentNo(), LocalDateTime.ofInstant(at, ZoneOffset.UTC), no)).isOne();
            for (var line : lines) {
                boolean gift = "GIFT".equals(line.itemKind());
                jdbc.update("""
                        INSERT INTO supply_shipment_item(id,shipment_id,order_item_id,order_gift_id,sku_id,is_gift,shipped_qty)
                        VALUES (?,?,?,?,8101,?,?)
                        """, batch * 10 + (gift ? 1 : 0), batch, gift ? null : id, gift ? id : null, gift, line.shippedQty());
                assertThat(jdbc.update("""
                        UPDATE supply_fulfillment_line SET shipped_qty=shipped_qty+?
                        WHERE source_line_id=? AND item_kind=? AND task_id=(SELECT task_id FROM supply_shipment WHERE id=?)
                        """, line.shippedQty(), id, line.itemKind(), batch)).isOne();
            }
            jdbc.update("UPDATE supply_fulfillment_task SET status=? WHERE order_no=?",
                    last ? "SHIPPED" : "PARTIAL_SHIPPED", no);
            shipments.recordShipment(shipment);
        });
        return shipment;
    }
}
