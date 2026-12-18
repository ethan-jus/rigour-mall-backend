package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.supply.api.OrderFulfillment.LineProgress;
import com.rigour.mall.supply.api.OrderFulfillment.Progress;
import com.rigour.mall.supply.api.OrderFulfillment.Stage;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 仓库实现交付前仅以测试替身提供进度，权限、订单、仓库名称和字典均经真实服务读取。 */
class AdminOrderFulfillmentWorkflowTest extends AdminHttpTestSupport {
    private static final String ORDER = "DD126160017817604097";
    private static final String DETAIL = "trade/orders/" + ORDER;

    @MockitoBean OrderFulfillment warehouse;
    @Autowired PlatformTransactionManager transactions;

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void readsLatestProgressAfterAuthorizationAndKeepsTheOrderWhenProgressIsUnavailable(CapturedOutput output) throws Exception {
        seed();
        var admin = new Browser();
        assertThat(admin.get(DETAIL).statusCode()).isEqualTo(401);
        admin.login("developer", BOOTSTRAP, 200);
        admin.write("POST", "system/accounts", account("plan-finance", 1L, "FINANCE"), 201);
        var finance = new Browser();
        finance.login("plan-finance", EMPLOYEE_PASSWORD, 200);
        assertThat(finance.get(DETAIL).statusCode()).isEqualTo(403);
        assertThat(admin.get("trade/orders/NOT-FOUND").statusCode()).isEqualTo(404);
        assertThat(admin.get(DETAIL + "?focusAfterSaleNo=NOT-HERE").statusCode()).isEqualTo(404);
        assertThat(admin.read("trade/orders?keyword=" + ORDER).get("total").asLong()).isEqualTo(1);
        verifyNoInteractions(warehouse);

        admin.write("POST", "system/roles", Map.of("code", "ORDER_READER", "name", "订单只读",
                "enabled", true, "grants", List.of(grant("orders", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("order-reader", 1L, "ORDER_READER"), 201);
        var reader = new Browser();
        reader.login("order-reader", EMPLOYEE_PASSWORD, 200);

        // 仓库回包顺序与成交行相反，赠品和实购在各自表里恰好同号。
        var gift = new LineProgress("GIFT", 36301, "TASK-G", "WAREHOUSE", 1, 1, 0, 0, null);
        var waiting = new Progress(ORDER, Stage.WAITING_STOCK, List.of(gift,
                new LineProgress("SALE", 36301, "TASK-S", "WAREHOUSE", 3, 1, 2, 0, "URGENT")));
        var ready = new Progress(ORDER, Stage.READY_TO_SHIP, List.of(gift,
                new LineProgress("SALE", 36301, "TASK-S", "WAREHOUSE", 3, 3, 0, 0, "URGENT")));
        when(warehouse.getFulfillmentProgress(ORDER))
                .thenReturn(new Progress(ORDER, Stage.NOT_STARTED, List.of()), waiting, waiting, ready,
                        new Progress("OTHER", Stage.WAITING_STOCK, List.of(new LineProgress("SALE", 36301,
                                "PRIVATE-TASK", "PRIVATE-WH", 3, 1, 2, 0, "PRIVATE-PLAN"))))
                .thenThrow(new IllegalStateException("仓库查询失败"))
                .thenAnswer(invocation -> new TransactionTemplate(transactions).execute(status -> {
                    throw new IllegalStateException("仓库事务参与外层订单查询时失败");
                }));
        var initial = admin.read(DETAIL);
        assertThat(initial.at("/fulfillment/stage").asString()).isEqualTo("NOT_STARTED");
        assertThat(initial.at("/fulfillment/lines").size()).isZero();

        var progress = admin.read(DETAIL).get("fulfillment");
        assertThat(progress.get("stageLabel").asString()).isEqualTo("等待备货");
        assertThat(progress.at("/lines/0/itemKind").asString()).isEqualTo("SALE");
        assertThat(progress.at("/lines/0/lineId").isString()).isTrue();
        assertThat(progress.at("/lines/0/lineId").asString()).isEqualTo("36301");
        assertThat(progress.at("/lines/0/productName").asString()).isEqualTo("成交台球巧粉");
        assertThat(progress.at("/lines/0/skuCode").asString()).isEqualTo("QA-SKU");
        assertThat(progress.at("/lines/0/warehouseName").asString()).isEqualTo("联调发货仓");
        assertThat(progress.at("/lines/0/shortageQty").asInt()).isEqualTo(2);
        assertThat(progress.at("/lines/0/urgentPlanNo").asString()).isEqualTo("URGENT");
        assertThat(progress.at("/lines/1/skuCode").asString()).isEqualTo("QA-GIFT");
        var restricted = reader.read(DETAIL);
        assertThat(restricted.at("/fulfillment/lines/0/urgentPlanNo").isNull()).isTrue();
        assertThat(restricted.toString()).doesNotContain("URGENT");

        jdbc.update("""
                UPDATE sys_dict_item SET item_label='齐套待发'
                WHERE dict_code='trade_fulfillment_stage' AND item_code='READY_TO_SHIP'
                """);
        var updated = admin.read(DETAIL);
        assertThat(updated.at("/fulfillment/stageLabel").asString()).isEqualTo("齐套待发");
        assertThat(updated.at("/fulfillment/lines/0/shortageQty").asInt()).isZero();
        assertThat(updated.at("/order/orderStatus").asString()).isEqualTo("PENDING_OUTBOUND");

        for (int i = 0; i < 3; i++) {
            var detail = admin.read(DETAIL);
            assertThat(detail.at("/fulfillment").isNull()).isTrue();
            assertThat(detail.get("logistics")).isEqualTo(initial.get("logistics"));
            assertThat(detail.toString()).doesNotContain("URGENT", "TASK-S");
        }
        verify(warehouse, times(7)).getFulfillmentProgress(ORDER);
        var logs = output.getAll().lines().filter(line -> line.contains("getFulfillmentProgress ")).toList();
        assertThat(logs).anyMatch(line -> line.contains("来源行=SALE/36301 任务=TASK-S 仓=WAREHOUSE")
                && line.contains("预占=1 缺货=2 实发=0 加急备货号=URGENT"));
        assertThat(String.join("\n", logs)).doesNotContain("PRIVATE-TASK", "PRIVATE-WH", "PRIVATE-PLAN");
        verifyMixedDispatch(admin);
    }

    private void verifyMixedDispatch(Browser admin) throws Exception {
        doReturn(null).when(warehouse).getFulfillmentProgress(ORDER);
        jdbc.update("""
                INSERT INTO supply_warehouse (id,warehouse_code,name,iam_unit_id,status,warehouse_type)
                VALUES (36312,'QA-HQ','测试总部仓',36312,'ENABLED','HQ'),
                       (36313,'QA-LOCAL','洛阳配送中心',36313,'ENABLED','REGIONAL')
                """);
        jdbc.update("UPDATE trade_order_item SET default_warehouse_code='QA-HQ' WHERE order_no=?", ORDER);
        jdbc.update("UPDATE trade_order_gift SET default_warehouse_code='QA-LOCAL' WHERE order_no=?", ORDER);
        jdbc.update("""
                INSERT INTO supply_fulfillment_task (id,task_no,order_no,warehouse_id,status)
                VALUES (36315,'TASK-HQ',?,36312,'PENDING')
                """, ORDER);
        // 总部已接单，城市仓赠品还没接单。实购与赠品行同号，按来源分仓，汇总不重复总部。
        var page = admin.read("trade/orders?keyword=" + ORDER);
        assertThat(page.at("/items/0/warehouseNames").valueStream().map(node -> node.asString()).toList())
                .containsExactly("测试总部仓", "洛阳配送中心");
        var detail = admin.read(DETAIL);
        assertThat(detail.at("/logistics/warehouseNames")).isEqualTo(page.at("/items/0/warehouseNames"));
        assertThat(detail.at("/logistics/routeName").asString()).isEqualTo("测试总部仓、洛阳配送中心（城市仓）");
        assertThat(detail.get("items").valueStream().map(item -> item.get("itemKind").asString() + ":"
                + item.at("/warehouseNames/0").asString()).toList()).containsExactlyInAnyOrder("SALE:测试总部仓", "GIFT:洛阳配送中心");
        // 配送任务改仓后，实购已经发完的原默认仓不再混入汇总。
        jdbc.update("UPDATE trade_order_item SET shipped_qty=ordered_qty WHERE order_no=?", ORDER);
        jdbc.update("UPDATE supply_fulfillment_task SET warehouse_id=36310,status='SHIPPED' WHERE id=36315");
        jdbc.update("""
                INSERT INTO supply_shipment (id,shipment_no,task_id,order_no,warehouse_id,delivery_mode,status,shipped_at)
                VALUES (36316,'QA-SHIP',36315,?,36310,'EXPRESS','SHIPPED','2026-12-16 02:00:00')
                """, ORDER);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id,shipment_id,order_item_id,sku_id,shipped_qty)
                VALUES (36317,36316,36301,36001,3)
                """);
        var changed = admin.read("trade/orders?keyword=" + ORDER);
        assertThat(changed.at("/items/0/warehouseNames").valueStream().map(node -> node.asString()).toList())
                .containsExactly("联调发货仓", "洛阳配送中心");
        var delivered = admin.read(DETAIL);
        assertThat(delivered.at("/logistics/warehouseNames")).isEqualTo(changed.at("/items/0/warehouseNames"));
        assertThat(delivered.get("items").valueStream().map(item -> item.get("itemKind").asString() + ":"
                + item.at("/warehouseNames/0").asString()).toList()).containsExactlyInAnyOrder("SALE:联调发货仓", "GIFT:洛阳配送中心");

        // 赠品改由总部实发。同号实购行仍显示自己的实际仓，旧配送明细缺少来源时不能猜仓。
        jdbc.update("UPDATE trade_order_gift SET delivered_qty=planned_qty WHERE order_no=?", ORDER);
        jdbc.update("""
                INSERT INTO supply_fulfillment_task (id,task_no,order_no,warehouse_id,status)
                VALUES (36318,'TASK-GIFT',?,36312,'SHIPPED')
                """, ORDER);
        jdbc.update("""
                INSERT INTO supply_shipment (id,shipment_no,task_id,order_no,warehouse_id,delivery_mode,status,shipped_at)
                VALUES (36319,'QA-SHIP-GIFT',36318,?,36312,'EXPRESS','SHIPPED','2026-12-16 03:00:00')
                """, ORDER);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id,shipment_id,order_gift_id,sku_id,is_gift,shipped_qty)
                VALUES (36320,36319,36301,36002,1,1)
                """);
        var actual = admin.read(DETAIL);
        assertThat(actual.get("items").valueStream().map(item -> {
            assertThat(item.get("warehouseNames").size()).isOne();
            return item.get("itemKind").asString() + ":" + item.at("/warehouseNames/0").asString();
        }).toList()).containsExactlyInAnyOrder("SALE:联调发货仓", "GIFT:测试总部仓");
        jdbc.update("UPDATE supply_shipment_item SET order_gift_id=NULL WHERE id=36320");
        assertThat(admin.read(DETAIL).get("items").valueStream().map(item -> item.get("itemKind").asString() + ":"
                + item.at("/warehouseNames/0").asString()).toList()).containsExactlyInAnyOrder("SALE:联调发货仓", "GIFT:洛阳配送中心");
    }

    private void seed() {
        jdbc.update("INSERT INTO identity_user (id,user_no,display_name) VALUES (36101,'QA-BUYER','联调买家')");
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,
                    payable_amount,status,created_at,paid_at)
                VALUES (126160017817604097,?,'PERSONAL','CASH','QA-BUYER',450,0,450,'TO_SHIP',
                        '2026-12-16 01:00:00','2026-12-16 01:01:00')
                """, ORDER);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,
                    sku_spec_snapshot,ordered_qty,shipped_qty,accepted_qty,unit_price,line_payable_amount)
                VALUES (36301,?,'SAL36001','QA-SPU','QA-SKU','成交台球巧粉','绿色',3,0,0,150.00,450.00)
                """, ORDER);
        jdbc.update("""
                INSERT INTO trade_order_gift (id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,delivered_qty)
                VALUES (36301,?,'QA-RULE','QA-GIFT','随单赠品巧粉袋',1,0)
                """, ORDER);
        jdbc.update("""
                INSERT INTO supply_warehouse (id,warehouse_code,name,iam_unit_id,status)
                VALUES (36310,'WAREHOUSE','联调发货仓',36310,'ENABLED')
                """);
    }
}
