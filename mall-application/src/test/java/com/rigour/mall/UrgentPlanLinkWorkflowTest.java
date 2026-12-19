package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.supply.api.OrderFulfillment.Create;
import com.rigour.mall.supply.api.OrderFulfillment.Line;
import com.rigour.mall.supply.api.StockPlans;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** 同一订单的实购和赠品使用相同长行号、不同发货仓。真实鉴权、履约、审批和详情查询。 */
class UrgentPlanLinkWorkflowTest extends AdminHttpTestSupport {
    private static final long ORDER_ID = 87101L;
    private static final String ORDER = "DD" + ORDER_ID;
    private static final String DETAIL = "trade/orders/" + ORDER;
    private static final long LINE = 9007199254740993L;
    private final Browser admin = new Browser();

    @Autowired OrderFulfillment fulfillment;
    @Autowired TransactionTemplate tx;
    @MockitoSpyBean StockPlans plans;

    @Test
    void casePurchaseKeepsItsOwnUnitAndPriceAlongsideBasePieces() throws Exception {
        admin.login("developer", BOOTSTRAP, 200);
        long caseId = 87102L;
        String caseOrder = "DD" + caseId;
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,
                    payable_amount,status,created_at)
                VALUES (?,?,'PERSONAL','CASH','QA-CASE',240,0,240,'PENDING_PAY',UTC_TIMESTAMP())
                """, caseId, caseOrder);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,
                    sku_spec_snapshot,ordered_qty,unit_price,line_payable_amount,sale_unit,sale_quantity,sale_unit_price,pieces_per_box)
                VALUES (87103,?,'SAL87102','CHECK-GOODS','CHECK-A','巧粉','蓝色',24,10,240,'CASE',2,120,12)
                """, caseOrder);
        var item = admin.read("trade/orders/" + caseOrder).at("/items/0");
        assertThat(item.get("quantity").asInt()).isEqualTo(24);
        assertThat(item.get("unitPrice").decimalValue()).isEqualByComparingTo("10");
        assertThat(item.at("/sale/unit").asString()).isEqualTo("CASE");
        assertThat(item.at("/sale/unitName").asString()).isEqualTo("箱");
        assertThat(item.at("/sale/quantity").asInt()).isEqualTo(2);
        assertThat(item.at("/sale/unitPrice").decimalValue()).isEqualByComparingTo("120");
    }

    @Test
    void linksOnlyAuthorizedTargetsInOneLookupAndTracksActualPurchaseProgress() throws Exception {
        admin.login("developer", BOOTSTRAP, 200);
        var sale = warehouse(admin, "实购收货仓");
        var gift = warehouse(admin, "赠品收货仓");
        prepare(sale.get("warehouseCode").asString(), gift.get("warehouseCode").asString());

        admin.read("trade/orders?keyword=" + ORDER);
        verifyNoInteractions(plans);
        var detail = admin.read(DETAIL);
        assertThat(detail.get("items").valueStream().allMatch(item -> item.path("sale").isNull())).isTrue();
        verify(plans).urgentPlanLinks(any(), eq(ORDER));
        var saleLine = line(detail, "SALE");
        var giftLine = line(detail, "GIFT");
        String saleId = saleLine.get("urgentPlanId").asString();
        String giftId = giftLine.get("urgentPlanId").asString();
        assertThat(saleLine.get("urgentPlanId").isString()).isTrue();
        assertThat(saleId).isNotEqualTo(giftId);
        assertThat(saleLine.get("urgentPlanView").asString()).isEqualTo("stock-plans");
        String path = "stock-plans/" + saleId;
        var plan = admin.read(path);
        assertThat(plan.at("/plan/sourceOrderNo").asString()).isEqualTo(ORDER);
        assertThat(plan.at("/plan/sourceItemKind").asString()).isEqualTo("SALE");
        assertThat(plan.at("/plan/sourceLineId").asString()).isEqualTo(Long.toString(LINE));
        assertThat(admin.read("stock-plans/" + giftId).at("/plan/sourceItemKind").asString()).isEqualTo("GIFT");

        var receiver = reader("LINK_RECEIVER", sale, "ALL", "arrivals");
        var buyer = reader("LINK_BUYER", sale, "ALL", "stockPlans.purchase");
        var reviewer = reader("LINK_REVIEW", gift, "ALL", "stockPlans.review");
        var scoped = reader("LINK_UNIT", gift, "UNIT", "stockPlans.review");
        var restricted = line(scoped.read(DETAIL), "GIFT");
        assertThat(restricted.get("urgentPlanNo").isNull()).isTrue();
        assertNoLink(restricted);
        assertThat(scoped.get("stock-plans/" + giftId).statusCode()).isEqualTo(200);
        assertThat(line(reviewer.read(DETAIL), "GIFT").get("urgentPlanId").asString()).isEqualTo(giftId);
        var outside = line(reviewer.read(DETAIL), "SALE");
        assertThat(outside.get("urgentPlanNo")).isEqualTo(plan.at("/plan/planNo"));
        assertNoLink(outside);
        assertThat(reviewer.get(path).statusCode()).isEqualTo(404);
        assertNoLink(line(receiver.read(DETAIL), "SALE"));
        assertNoLink(line(buyer.read(DETAIL), "SALE"));
        assertThat(receiver.get("arrivals/" + saleId).statusCode()).isEqualTo(404);

        approve(saleId);
        approve(giftId);
        var approved = receiver.read(DETAIL);
        assertThat(line(approved, "SALE").get("urgentPlanView").asString()).isEqualTo("arrivals");
        assertThat(line(approved, "SALE").get("urgentPlanId").asString()).isEqualTo(saleId);
        assertNoLink(line(approved, "GIFT"));
        assertThat(receiver.get("arrivals/" + giftId).statusCode()).isEqualTo(404);
        assertThat(receiver.get(path).statusCode()).isEqualTo(404);
        assertThat(line(buyer.read(DETAIL), "SALE").get("urgentPlanView").asString()).isEqualTo("stock-plans");
        assertNoLink(line(buyer.read(DETAIL), "GIFT"));
        assertThat(buyer.read(path).get("reviews").size()).isZero();
        assertThat(admin.read(path).get("reviews").size()).isOne();
        verifyPartialReceipt(receiver, saleId, plan.at("/items/0/id").asString());

        // 附加批查失败时，详情及获准查看的编号仍可用于人工核对，入口必须关闭。
        doThrow(new IllegalStateException("批查暂不可用"))
                .doAnswer(call -> tx.execute(status -> {
                    throw new IllegalStateException("批查参与外部只读事务时失败");
                })).when(plans).urgentPlanLinks(any(), eq(ORDER));
        for (int attempt = 0; attempt < 2; attempt++) {
            var degraded = admin.read(DETAIL);
            assertThat(degraded.get("items").size()).isEqualTo(2);
            assertThat(line(degraded, "SALE").get("shortageQty").asInt()).isEqualTo(11);
            assertThat(line(degraded, "SALE").get("urgentPlanNo")).isEqualTo(saleLine.get("urgentPlanNo"));
            assertNoLink(line(degraded, "SALE"));
            assertNoLink(line(degraded, "GIFT"));
        }
    }

    private void verifyPartialReceipt(Browser receiver, String id, String itemId) throws Exception {
        admin.write("POST", "stock-plans/" + id + "/deliveries", Map.of("requestKey", key(), "version", 2,
                "carrierName", "模拟供货", "trackingNo", key(), "shippedOn", "2026-12-16",
                "items", List.of(Map.of("planItemId", itemId, "shippedQty", 10))), 201);
        String path = "arrivals/" + id;
        var batch = receiver.read(path).at("/deliveryItems/0");
        admin.write("POST", path + "/deliveries/" + batch.get("deliveryId").asString() + "/receipts",
                Map.of("requestKey", key(), "version", 3, "remark", "模拟拒收",
                        "items", List.of(Map.of("deliveryItemId", batch.get("id").asString(),
                                "qualifiedQty", 5, "rejectedQty", 1))), 201);
        var current = receiver.read(path);
        assertThat(current.get("reviews").size()).isZero();
        assertThat(current.get("receipts").size()).isOne();
        assertThat(current.at("/plan/requestedQty").asInt()).isEqualTo(16);
        assertThat(current.at("/plan/shippedQty").asInt()).isEqualTo(10);
        assertThat(current.at("/plan/qualifiedQty").asInt()).isEqualTo(5);
        assertThat(current.at("/plan/rejectedQty").asInt()).isOne();
        assertThat(current.at("/plan/pendingQty").asInt()).isEqualTo(4);
        assertThat(current.at("/plan/sourceShortageQty").asInt()).isEqualTo(11);
        assertThat(current.at("/plan/remainingQty").asInt()).isEqualTo(7);
        var sale = line(receiver.read(DETAIL), "SALE");
        assertThat(sale.get("shortageQty").asInt()).isEqualTo(11);
        assertThat(sale.get("shippedQty").asInt()).isZero();
    }

    private Browser reader(String code, JsonNode warehouse, String scope, String permission) throws Exception {
        admin.write("POST", "system/roles", Map.of("code", code, "name", code, "enabled", true,
                "grants", List.of(grant("orders", "ALL"), grant("stockPlans", scope), grant(permission, "UNIT"))), 201);
        admin.write("POST", "system/accounts", account(code, warehouse.get("iamUnitId").asLong(), code), 201);
        var browser = new Browser();
        browser.login(code, EMPLOYEE_PASSWORD, 200);
        return browser;
    }

    private void approve(String id) throws Exception {
        admin.write("POST", "stock-plans/" + id + "/reviews", Map.of("requestKey", key(),
                "version", 1, "decision", "APPROVED", "comment", "审批记录只对审批人可见"), 201);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static JsonNode line(JsonNode detail, String kind) {
        return detail.at("/fulfillment/lines").valueStream()
                .filter(row -> kind.equals(row.get("itemKind").asString()))
                .findFirst().orElseThrow();
    }

    private static void assertNoLink(JsonNode row) {
        assertThat(row.get("urgentPlanId").isNull()).isTrue();
        assertThat(row.get("urgentPlanView").isNull()).isTrue();
    }

    private void prepare(String sale, String gift) {
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,
                    payable_amount,status,created_at,paid_at)
                VALUES (?,?,'PERSONAL','CASH','QA-LINK',160,0,160,'TO_SHIP',UTC_TIMESTAMP(),UTC_TIMESTAMP())
                """, ORDER_ID, ORDER);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,
                    sku_spec_snapshot,ordered_qty,unit_price,line_payable_amount,default_warehouse_code)
                VALUES (?,?,'SAL87101','CHECK-GOODS','CHECK-A','模拟商品','标准装',16,10,160,?)
                """, LINE, ORDER, sale);
        jdbc.update("""
                INSERT INTO trade_order_gift (id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,default_warehouse_code)
                VALUES (?,?,'QA-RULE','CHECK-B','模拟赠品',3,?)
                """, LINE, ORDER, gift);
        var lines = List.of(new Line("SALE", LINE, "CHECK-A", sale, 16), new Line("GIFT", LINE, "CHECK-B", gift, 3));
        tx.executeWithoutResult(status -> fulfillment.createFulfillment(new Create(ORDER, key(), lines)));
        // 编号刻意不同于 BH + 主键，反查只能依据履约行持有的计划 ID。
        jdbc.update("""
                UPDATE supply_stock_plan p JOIN supply_fulfillment_line l ON l.urgent_plan_id = p.id
                JOIN supply_fulfillment_task t ON t.id = l.task_id
                SET p.plan_no = CONCAT('QA-LINK-', l.item_kind) WHERE t.order_no = ?
                """, ORDER);
    }
}
