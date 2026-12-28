package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.Metadata;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.Inventory;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleCommands;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Apply;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Check;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Closure;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.DeliveryMode;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Receipt;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Reserve;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Quality;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Return;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.ReturnMode;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Review;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Selection;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Ship;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Type;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
import com.rigour.mall.usecase.dashboard.Overview;
import com.rigour.mall.usecase.finance.ledger.CashPaymentSettlement;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class AfterSaleWorkflowTest extends AdminHttpTestSupport {
    @Autowired Inventory inventory;
    @Autowired AfterSaleCommands commands;
    @Autowired CashPaymentSettlement cash;
    @Autowired AfterSaleQueries queries;
    @Autowired StaffPlatform staff;
    @Autowired SqlSession sql;
    @Autowired StringRedisTemplate tokens;
    @MockitoBean FileStorage files;

    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private final int number = SEQUENCE.incrementAndGet();
    private final int base = number * 1000;
    private final int orderId = 45201 + base;
    private final String order = "DD" + orderId;
    private final String pathPrefix = "orders/" + order + "/after-sales";
    private final Browser admin = new Browser();
    private final AfterSaleAccess buyer = AfterSaleAccess.buyer(45101 + base);
    private AfterSaleAccess sales;
    private AfterSaleAccess local;
    private long warehouseId;

    @BeforeEach
    void setUp() throws Exception {
        admin.login("developer", BOOTSTRAP, 200);
        jdbc.update("""
                INSERT INTO identity_user (id,user_no,display_name)
                VALUES (?,?,'测试买家'),(?,?,'非下单人')
                """, 45101 + base, "QA-AF-BUYER" + number, 45102 + base, "QA-AF-OTHER" + number);
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,
                    discount_amount,payable_amount,status,paid_at,completed_at)
                VALUES (?,?,'PERSONAL','CASH',?,50,0,50,'COMPLETED',UTC_TIMESTAMP(),UTC_TIMESTAMP())
                """, orderId, order, "QA-AF-BUYER" + number);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,sku_spec_snapshot,
                    ordered_qty,shipped_qty,accepted_qty,unit_price,line_payable_amount)
                VALUES (?,?,'QA-AF-SALE','CHECK-GOODS','CHECK-A','同名商品','标准装',5,5,5,10,50)
                """, 45301 + base, order);
        jdbc.update("""
                INSERT INTO trade_order_gift (id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,delivered_qty)
                VALUES (?,?,'QA-AF-RULE','CHECK-A','同名商品',1,1)
                """, 45301 + base, order);
        var here = warehouse(admin, "售后甲仓" + number);
        warehouseId = here.get("id").asLong();
        seed(45401 + base, warehouseId, false, 5);
        seed(45402 + base, warehouse(admin, "售后乙仓" + number).get("id").asLong(), true, 1);
        var actor = new Actor(staff.access("developer"), "127.0.0.1");
        sales = AfterSaleAccess.admin(actor, null);
        local = AfterSaleAccess.admin(actor, warehouseId);
    }

    private void seed(int id, long warehouse, boolean gift, int quantity) {
        String kind = gift ? "GIFT" : "SALE";
        String no = "QA-SHIP-" + id;
        jdbc.update("""
                INSERT INTO supply_fulfillment_task (id,task_no,order_no,warehouse_id,status)
                VALUES (?,?,?,?,'SHIPPED')
                """, id, "QA-TASK-" + id, order, warehouse);
        jdbc.update("""
                INSERT INTO supply_fulfillment_line
                    (id,task_id,item_kind,source_line_id,sku_id,sku_code,product_name,quantity,shipped_qty)
                VALUES (?,?,?,?,8101,'CHECK-A','同名商品',?,?)
                """, id, id, kind, 45301 + base, quantity, quantity);
        jdbc.update("""
                INSERT INTO supply_shipment (id,shipment_no,task_id,order_no,warehouse_id,status,shipped_at)
                VALUES (?,?,?,?,?,'SHIPPED',UTC_TIMESTAMP())
                """, id, no, id, order, warehouse);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id,shipment_id,order_item_id,order_gift_id,sku_id,is_gift,shipped_qty)
                VALUES (?,?,?,?,8101,?,?)
                """, id, id, gift ? null : 45301 + base, gift ? 45301 + base : null, gift, quantity);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance
                    (id,order_no,shipment_no,acceptance_no,accept_mode,confirmer_id,accepted_at)
                VALUES (?,?,?,?,'BUYER_CONFIRM',?,UTC_TIMESTAMP())
                """, id, order, no, "QA-RECEIPT-" + id, 45101 + base);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance_item (id,acceptance_id,order_item_id,item_kind,accepted_qty)
                VALUES (?,?,?,?,?)
                """, id, id, 45301 + base, kind, quantity);
    }

    private Apply apply(Type type, int quantity) {
        return new Apply(type, "破损", null, List.of(new Selection(45401 + base, quantity)), List.of());
    }

    @Test
    void pendingRepaymentBlocksNewStaffReturnButNotExchange() {
        jdbc.update("""
                UPDATE trade_order SET order_type='CLUB',pay_mode='CREDIT',club_code='QA-CLUB',paid_at=NULL,
                    current_price_version_no=1,freight_amount=0,credit_term_code='NET30',credit_term_days=30 WHERE id=?
                """, orderId);
        jdbc.update("UPDATE trade_order_item SET sale_quantity=5,line_discount_amount=0 WHERE order_no=?", order);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (?,?,1,'SYSTEM_QUOTE',50,1,50)
                """, orderId, order);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,due_date)
                SELECT id,?,order_no,club_code,50,DATE(created_at + INTERVAL 8 HOUR) + INTERVAL 30 DAY
                FROM trade_order WHERE id=?
                """, "AR" + orderId, orderId);
        jdbc.update("""
                INSERT INTO contract_order_agreement(id,contract_no,order_no,club_code,template_code,template_version_no,
                    contract_amount,credit_days,due_date,status,signed_at,signer_user_no,sign_mode,signature_image,signed_pdf)
                SELECT id,?,order_no,club_code,'CT-30',1,50,30,DATE(created_at + INTERVAL 8 HOUR) + INTERVAL 30 DAY,
                    'SIGNED',created_at,user_no,'HANDWRITING',JSON_OBJECT('file_key','test/example.png'),
                    JSON_OBJECT('file_key','test/example.pdf') FROM trade_order WHERE id=?
                """, "HT" + orderId, orderId);
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,amount,status,price_version_no,repayment_expire_at)
                VALUES (?, ?, ?, 'WECHAT', 50, 'PENDING', 1, UTC_TIMESTAMP(6) + INTERVAL 15 MINUTE)
                """, orderId, "ZF" + orderId, order);
        jdbc.update("INSERT INTO credit_account(id,club_code,credit_limit,used_amount) VALUES (?,'QA-CLUB',100,50)",
                orderId);
        jdbc.update("INSERT INTO credit_reservation(id,account_id,order_no,reserved_amount) VALUES (?,?,?,50)",
                orderId, orderId, order);
        var refund = apply(Type.RETURN_REFUND, 1);
        for (String state : List.of("PENDING", "SUCCEEDED", "RECONCILE_NEEDED")) {
            jdbc.update("UPDATE finance_payment_txn SET status=? WHERE order_no=?", state, order);
            assertThatThrownBy(() -> commands.apply(sales, order, "pending-repay", refund))
                    .isInstanceOfSatisfying(BizException.class,
                            error -> assertThat(error.reason().number()).isEqualTo("72000248"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM aftersale_request WHERE order_no=?",
                    Integer.class, order)).isZero();
        }
        assertThat(commands.apply(sales, order, "exchange-repay", apply(Type.EXCHANGE, 1)).afterSaleNo()).isNotBlank();
        jdbc.update("UPDATE finance_payment_txn SET status='CLOSED' WHERE order_no=?", order);
        assertThat(commands.apply(sales, order, "pending-repay", refund).afterSaleNo()).isNotBlank();
    }

    @Test
    void warehouseViewerCannotProbeOrdersViaSalesOperations() throws Exception {
        long unit = jdbc.queryForObject("SELECT iam_unit_id FROM supply_warehouse WHERE id=?", Long.class, warehouseId);
        admin.write("POST", "system/roles", Map.of("code", "AF_READ", "name", "本仓售后查看",
                "enabled", true, "grants", List.of(grant("warehouseDetail", "UNIT"),
                        grant("warehouseDetail.afterSale", "UNIT"))), 201);
        admin.write("POST", "system/accounts", account("af-reader", unit, "AF_READ"), 201);
        var reader = new Browser();
        reader.login("af-reader", EMPLOYEE_PASSWORD, 200);
        String scope = "?warehouseId=" + warehouseId;
        var form = apply(Type.EXCHANGE, 1);
        String no = commands.apply(buyer, order, "private", form).afterSaleNo();
        assertThat(reader.get(pathPrefix + "/" + no).statusCode()).isEqualTo(403);
        var view = reader.read(pathPrefix + "/" + no + scope);
        assertThat(view.get("allowedActions").size()).isOne();
        assertThat(view.path("customer").asString("")).isEmpty();
        assertThat(reader.get(pathPrefix + "/options" + scope).statusCode()).isEqualTo(403);
        assertThat(reader.get("orders/NO-ORDER/after-sales/options" + scope).statusCode()).isEqualTo(403);
        var viewer = AfterSaleAccess.admin(new Actor(staff.access("af-reader"), "127.0.0.1"), warehouseId);
        assertThatThrownBy(() -> commands.apply(viewer, "NO-ORDER", "wrong", form))
                .isInstanceOfSatisfying(BizException.class, error -> assertThat(error.httpStatus()).isEqualTo(403));
    }

    /** 退货需先有可信的原支付、成交版本和全额核销，换货不校验资金。 */
    private void confirmPayment() {
        jdbc.update("""
                UPDATE trade_order SET created_at=paid_at - INTERVAL 1 MINUTE,current_price_version_no=1,
                    freight_amount=0 WHERE order_no=?
                """, order);
        jdbc.update("""
                UPDATE trade_order_item SET sale_quantity=5,line_discount_amount=0 WHERE order_no=?
                """, order);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (?,?,1,'SYSTEM_QUOTE',50,1,50)
                """, orderId, order);
        jdbc.update("INSERT INTO finance_receivable(id,receivable_no,order_no,receivable_amount) VALUES (?,?,?,50)",
                orderId, "AR" + orderId, order);
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                SELECT id,?,order_no,'WECHAT',?,50,'SUCCEEDED',paid_at,current_price_version_no FROM trade_order WHERE order_no=?
                """, "ZF" + orderId, "WX" + orderId, order);
        assertThat(cash.settle(order, "WX" + orderId)).isTrue();
    }

    @Test
    void refundRequiresPurchasedItemsButGiftExchangeStillWorks() throws Exception {
        jdbc.update("UPDATE trade_order_gift SET sku_spec_snapshot='赠品小规格' WHERE order_no=?", order);
        assertThat(queries.options(buyer, order).items()).filteredOn(g -> "GIFT".equals(g.itemKind()))
                .singleElement().satisfies(g -> assertThat(g.spec()).isEqualTo("赠品小规格"));
        var gift = List.of(new Selection(45402 + base, 1));
        var body = new Apply(Type.RETURN_REFUND, "退赠品", null, gift, List.of());
        var denied = mini(45101 + base, pathPrefix, body, "gift-refund");
        assertThat(denied.statusCode()).as(denied.body()).isEqualTo(400);
        assertThat(denied.body()).contains("实购商品");
        assertThat(mini(45101 + base, pathPrefix, apply(Type.RETURN_REFUND, 1), "no-payment").statusCode()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM aftersale_request WHERE order_no=?", Integer.class, order)).isZero();
        var exchange = new Apply(Type.EXCHANGE, "赠品破损", null, gift, List.of());
        assertThat(mini(45101 + base, pathPrefix, exchange, "gift-exchange").statusCode()).isEqualTo(201);
    }

    @Test
    void buyerHttpReplayRejectionAndActualSignatures() throws Exception {
        var options = admin.read(pathPrefix + "/options?warehouseId=" + warehouseId);
        assertThat(options.at("/items/0/shipmentItemId").isString()).isTrue();
        assertThat(options.at("/items/0/receiptId").asString()).isEqualTo(String.valueOf(45401 + base));
        assertThat(mini(45102 + base, pathPrefix + "/options", null, "").statusCode()).isEqualTo(404);
        confirmPayment();
        var body = apply(Type.RETURN_REFUND, 3);
        var first = mini(45101 + base, pathPrefix, body, "same");
        assertThat(first.statusCode()).as(first.body()).isEqualTo(201);
        assertThat(mini(45101 + base, pathPrefix, body, "same").body()).isEqualTo(first.body());
        assertThat(mini(45101 + base, pathPrefix, apply(Type.EXCHANGE, 2), "same").statusCode()).isEqualTo(409);
        assertThat(mini(45101 + base, pathPrefix, apply(Type.EXCHANGE, 0), "bad").statusCode()).isEqualTo(400);
        String no = json.readTree(first.body()).get("afterSaleNo").asString();
        assertThat(admin.read(pathPrefix + "/" + no).path("customer").asString("")).isEqualTo("QA-AF-BUYER" + number);
        assertThat(admin.read("trade/orders/" + order).at("/afterSales/0/allowedActions").toString()).contains("REVIEW");
        assertThat(queries.options(local, order).items().getFirst().available()).isEqualTo(2);
        assertThatThrownBy(() -> commands.review(local, order, no, "bad", new Review(1, false, "")))
                .isInstanceOf(BizException.class);
        commands.review(local, order, no, "reject", new Review(1, false, "凭证不清晰"));
        assertThat(queries.options(local, order).items().getFirst().available()).isEqualTo(5);
        assertThat(mini(45101 + base, pathPrefix + "/" + no, null, "").body()).contains("凭证不清晰");
        jdbc.update("UPDATE trade_delivery_acceptance SET accept_mode='AUTO_TIMEOUT' WHERE order_no=?", order);
        assertThat(queries.options(buyer, order).items()).isEmpty();
    }

    private HttpResponse<String> mini(long user, String path, Object body, String key) throws Exception {
        byte[] opaque = new byte[32];
        new SecureRandom().nextBytes(opaque);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(opaque);
        tokens.opsForValue().set("rigour:mall:auth:mini:token:" + token, user + "|1", Duration.ofMinutes(5));
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/mini/v1/" + path))
                .header("Authorization", "Bearer " + token);
        if (body != null) {
            request.header("Idempotency-Key", key).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void dashboardSeparatesSaleAndGiftWithSameSourceAndSku() {
        var gift = new Apply(Type.EXCHANGE, "赠品破损", null,
                List.of(new Selection(45402 + base, 1)), List.of());
        String giftNo = commands.apply(buyer, order, "gift", gift).afterSaleNo();
        assertThat(dashboardCases(45401 + base)).isEmpty();
        assertThat(dashboardCases(45402 + base)).containsExactly(giftNo);

        // 同一来源行拆到另一仓的任务，不应显示已发仓的售后。
        jdbc.update("""
                INSERT INTO supply_fulfillment_line
                    (id,task_id,item_kind,source_line_id,sku_id,sku_code,product_name,quantity,shipped_qty)
                VALUES (?,?,'GIFT',?,8101,'CHECK-A','同名商品',1,0)
                """, 45403 + base, 45401 + base, 45301 + base);
        assertThat(dashboardCases(45403 + base)).isEmpty();

        String legacy = commands.apply(buyer, order, "sale", apply(Type.RETURN_REFUND, 1)).afterSaleNo();
        jdbc.update("UPDATE aftersale_request_item SET item_kind = NULL WHERE aftersale_no = ?", legacy);
        assertThat(dashboardCases(45401 + base)).containsExactly(legacy);
        assertThat(dashboardCases(45402 + base)).containsExactly(giftNo);
    }

    private List<String> dashboardCases(long line) {
        List<Overview.AfterSale> rows = sql.selectList("com.rigour.mall.usecase.dashboard.OverviewMapper.afterSales",
                Map.of("line", line));
        return rows.stream().map(Overview.AfterSale::number).toList();
    }

    @Test
    void crossWarehouseReceiptDoesNotCompleteOtherGoodsOrReleaseInvoice() throws Exception {
        jdbc.update("UPDATE trade_order_gift SET sku_spec_snapshot='赠品小规格' WHERE order_no=?", order);
        var form = new Apply(Type.RETURN_REFUND, "质量问题", "跨仓说明",
                List.of(new Selection(45401 + base, 3), new Selection(45402 + base, 1)), List.of());
        String no = commands.apply(buyer, order, "case", form).afterSaleNo();
        var summary = admin.read("trade/orders/" + order);
        assertThat(summary.at("/items/1/afterSaleNo").asString()).isEqualTo(no);
        var lines = summary.at("/afterSales/0/lines");
        assertThat(lines.size()).isEqualTo(2);
        assertThat(List.of(lines.get(0).path("appliedQty").asInt(), lines.get(1).path("appliedQty").asInt()))
                .containsExactlyInAnyOrder(3, 1);
        // 两张成交明细表可以有相同的主键，必须同时看实购或赠品类型。
        assertThat(lines.get(0).path("orderItemId").asString()).isEqualTo(lines.get(1).path("orderItemId").asString());
        assertThat(lines.get(0).path("itemKind").asString()).isEqualTo("SALE");
        assertThat(lines.get(0).path("skuSpec").asString()).isEqualTo("标准装");
        assertThat(lines.get(1).path("itemKind").asString()).isEqualTo("GIFT");
        assertThat(lines.get(1).path("skuSpec").asString()).isEqualTo("赠品小规格");
        for (var line : lines) assertThat(line.path("returnedQty").isNull()).isTrue();
        var here = queries.detail(local, order, no);
        assertThat(here.items()).hasSize(1);
        assertThat(here.description()).isNull();
        assertThat(here.customer()).isNull();
        assertThat(here.allowedActions()).containsExactly("DETAIL");
        assertThatThrownBy(() -> commands.review(local, order, no, "local", new Review(1, true, null)))
                .isInstanceOf(BizException.class);
        approveAndReturn(no);
        var goods = queries.detail(sales, order, no).items();
        var other = new Check(3, goods.getLast().itemId(), 1, Quality.QUALIFIED, null, List.of());
        assertThatThrownBy(() -> commands.check(local, order, no, "wrong", other)).isInstanceOf(BizException.class);
        var check = new Check(3, goods.getFirst().itemId(), 3, Quality.QUALIFIED, null, List.of());
        commands.check(local, order, no, "receive", check);
        commands.check(local, order, no, "receive", check);
        assertThatThrownBy(() -> commands.check(sales, order, no, "old", other)).isInstanceOf(BizException.class);
        var updated = queries.detail(sales, order, no);
        assertThat(updated.status()).isEqualTo("INSPECTING");
        assertThat(updated.allowedActions()).doesNotContain("SETTLE", "CLOSE");
        assertThat(queries.detail(local, order, no).settlement()).isNull();
        assertThat(queries.detail(buyer, order, no).settlement()).isNull();
        assertThat(snapshot().balances()).singleElement().satisfies(b -> assertThat(b.availableQty()).isEqualTo(3));
        assertThat(snapshot().ledger()).extracting(Inventory.Entry::bizType).containsExactly("AFTERSALE_IN");
        var inspected = admin.read("trade/orders/" + order).at("/afterSales/0/lines");
        assertThat(inspected.get(0).path("differenceReceivedQty").isNull()).isTrue();
        assertThat(inspected.get(0).path("returnedQty").asInt()).isEqualTo(3);
        assertThat(inspected.get(1).path("returnedQty").isNull()).isTrue();
        assertThat(updated.items().getLast().received()).isZero();
        assertThat(updated.items().getFirst().progress()).isEqualTo("DONE");
        assertThat(updated.items().getFirst().stockReceived()).isTrue();
        assertThat(updated.items().getLast().stockReceived()).isFalse();
        assertThat(queries.detail(buyer, order, no).items().getFirst().stockReceived()).isNull();
        var rows = admin.read("supply/warehouses/" + warehouseId + "/inventory").get("activities");
        assertThat(rows.toString()).contains("RETURNED", no).doesNotContain("QA-SHIP-" + (45402 + base));
        assertThat(admin.read("trade/orders/" + order).at("/invoice/blockedReason").asString()).contains("售后");
    }

    private void approveAndReturn(String no) {
        commands.review(sales, order, no, "approve" + number, new Review(1, true, null));
        commands.register(buyer, order, no, "return", new Return(2, ReturnMode.PICKUP, null, null, "已交接", List.of()));
    }

    @Test
    void concurrentClaimsAndReviewsSerializeAndShortageRemainsOpen() throws Exception {
        var form = apply(Type.RETURN_REFUND, 3);
        race(() -> commands.apply(buyer, order, "one", form), () -> commands.apply(local, order, "two", form));
        String no = queries.list(buyer, order).getFirst().afterSaleNo();
        var review = new Review(1, true, null);
        race(() -> commands.review(local, order, no, "a", review), () -> commands.review(sales, order, no, "b", review));
        commands.register(sales, order, no, "take", new Return(2, ReturnMode.PICKUP, null, null, "取货", List.of()));
        long item = queries.detail(local, order, no).items().getFirst().itemId();
        commands.check(local, order, no, "part", new Check(3, item, 2, Quality.QUALIFIED, "少一件", List.of()));
        var detail = queries.detail(local, order, no);
        assertThat(detail.items().getFirst().progress()).isEqualTo("DIFFERENCE");
        assertThat(detail.items().getFirst().received()).isEqualTo(2);
        var shortage = admin.read("trade/orders/" + order).at("/afterSales/0/lines/0");
        assertThat(shortage.path("appliedQty").asInt()).isEqualTo(3);
        assertThat(shortage.path("differenceReceivedQty").asInt()).isEqualTo(2);
        assertThat(shortage.path("returnedQty").isNull()).isTrue();
        assertThat(admin.read("trade/orders/" + order).get("items").valueStream()
                .allMatch(row -> row.get("returnedQty").isNull())).isTrue();
        assertThat(detail.history()).hasSize(4);
        assertThat(snapshot().ledger()).isEmpty();
        assertThatThrownBy(() -> commands.close(sales, order, no, "early", new Closure(4, "")))
                .isInstanceOf(BizException.class);
        assertThat(detail.allowedActions()).containsExactly("DETAIL");
        assertThat(queries.options(local, order).items().getFirst().available()).isEqualTo(2);
    }

    private void race(Callable<?> first, Callable<?> second) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> submit(first));
            var b = pool.submit(() -> submit(second));
            assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(200, 409);
        }
    }

    private int submit(Callable<?> call) throws Exception {
        try {
            call.call();
            return 200;
        } catch (BizException ex) {
            return ex.httpStatus();
        }
    }

    private Set<Long> units() {
        return Set.of(jdbc.queryForObject("SELECT iam_unit_id FROM supply_warehouse WHERE id=?", Long.class, warehouseId));
    }

    private Inventory.Snapshot snapshot() {
        return inventory.snapshot(units(), warehouseId);
    }

    private void replenish() {
        var operator = new Inventory.Operator(local.id(), units(), "exchange-stock-" + number);
        inventory.receive(operator, warehouseId, List.of(new Inventory.Input(8101, "PIECE", 1, 1)), "预备换货");
    }

    @Test
    void shortageCannotResendReturnedGoodsAndNeedsNewReservation() throws Exception {
        String no = commands.apply(local, order, "lack", apply(Type.EXCHANGE, 1)).afterSaleNo();
        approveAndReturn(no);
        long id = queries.detail(local, order, no).items().getFirst().itemId();
        commands.check(local, order, no, "receive-lack", new Check(3, id, 1, Quality.QUALIFIED, "", List.of()));
        var waiting = queries.detail(local, order, no);
        assertThat(waiting.items().getFirst().progress()).isEqualTo("WAIT_STOCK");
        assertThat(waiting.allowedActions()).containsExactly("DETAIL", "RESERVE");
        var retry = new Reserve(4, id);
        assertThatThrownBy(() -> commands.reserve(local, order, no, "empty", retry)).isInstanceOf(BizException.class);
        assertThat(queries.detail(sales, order, no).version()).isEqualTo(4);
        replenish();
        commands.reserve(local, order, no, "ready", retry);
        commands.reserve(local, order, no, "ready", retry);
        assertThat(queries.detail(local, order, no).allowedActions()).containsExactly("DETAIL", "EXCHANGE_SHIP");
        assertThat(snapshot().balances()).singleElement().satisfies(b -> {
            assertThat(b.availableQty()).isOne();
            assertThat(b.reservedQty()).isOne();
        });
        var rows = admin.read("supply/warehouses/" + warehouseId + "/inventory").get("activities");
        assertThat(rows.toString()).contains("EXCHANGE_SHIP", "signedQty", no);
    }

    @Test
    void exchangeRequiresOwnPhotoAndSeparateTracking() throws Exception {
        replenish();
        String no = commands.apply(local, order, "case", apply(Type.EXCHANGE, 1)).afterSaleNo();
        approveAndReturn(no);
        long id = queries.detail(local, order, no).items().getFirst().itemId();
        commands.check(local, order, no, "check", new Check(3, id, 1, Quality.QUALIFIED, "", List.of()));
        var missing = new Ship(4, id, DeliveryMode.EXPRESS, null, "", "", List.of(65L));
        assertThatThrownBy(() -> commands.ship(local, order, no, "missing", missing)).isInstanceOf(BizException.class);
        var empty = new Ship(4, id, DeliveryMode.SELF, null, null, "", List.of());
        assertThatThrownBy(() -> commands.ship(local, order, no, "no-photo", empty)).isInstanceOf(BizException.class);
        var owner = new Owner("aftersale_exchange_ship", id);
        var ship = new Ship(4, id, DeliveryMode.EXPRESS, null, "TEST-NEW", "", List.of(65L));
        when(files.metadata(owner, 65)).thenReturn(photo(999), photo(local.id()));
        when(files.downloadUrl(owner, 65)).thenReturn("https://example.invalid/new");
        assertThatThrownBy(() -> commands.ship(local, order, no, "bad", ship)).isInstanceOf(BizException.class);
        assertThat(queries.detail(sales, order, no).version()).isEqualTo(4);
        assertThat(snapshot().balances().getFirst().reservedQty()).isOne();
        commands.ship(local, order, no, "ok", ship);
        commands.ship(local, order, no, "ok", ship);
        assertThat(snapshot().balances().getFirst().reservedQty()).isZero();
        assertThat(snapshot().balances().getFirst().availableQty()).isOne();
        var result = queries.detail(local, order, no);
        // 容器和应用时钟可以有偏差。按同一售后单的明细和动作定位凭证，不靠时间排序猜测。
        assertThat(result.history()).filteredOn(e -> "EXCHANGE_SHIP".equals(e.stage())
                && Long.valueOf(id).equals(e.itemId())).singleElement().satisfies(event -> {
                    assertThat(event.photos()).containsExactly("https://example.invalid/new");
                    assertThat(event.trackingNo()).isEqualTo("TEST-NEW");
                });
        long unit = jdbc.queryForObject("SELECT iam_unit_id FROM supply_warehouse WHERE id=?", Long.class, warehouseId);
        admin.write("POST", "system/roles", Map.of("code", "ORDER_VIEW_ONLY", "name", "仅查看本单售后",
                "enabled", true, "grants", List.of(grant("orders", "ALL"))), 201);
        admin.write("POST", "system/accounts", account("order-view-only", unit, "ORDER_VIEW_ONLY"), 201);
        var reader = new Browser();
        reader.login("order-view-only", EMPLOYEE_PASSWORD, 200);
        var summary = reader.read("trade/orders/" + order);
        assertThat(summary.get("items").valueStream().allMatch(row -> row.get("returnedQty").isNull())).isTrue();
        assertThat(summary.get("items").valueStream().allMatch(row -> row.get("exchangedQty").isNull())).isTrue();
        assertThat(summary.at("/afterSales/0/allowedActions/0").asString()).isEqualTo("DETAIL");
        var snapshot = reader.read(pathPrefix + "/" + no);
        assertThat(snapshot.at("/allowedActions/0").asString()).isEqualTo("DETAIL");
        assertThat(snapshot.get("allowedActions").size()).isOne();
        assertThat(snapshot.get("history").toString()).contains("https://example.invalid/new");
        assertThat(reader.get(pathPrefix + "/options").statusCode()).isEqualTo(403);
        assertThat(reader.get(pathPrefix + "/" + no + "?warehouseId=" + warehouseId).statusCode()).isEqualTo(403);
        assertThat(reader.get(pathPrefix + "/SH99999998").statusCode()).isEqualTo(404);
        assertThat(reader.get("orders/DD99999998/after-sales/" + no).statusCode()).isEqualTo(404);
        assertThat(summary.at("/afterSales/0/shipping").valueStream()
                .filter(e -> "EXCHANGE_SHIP".equals(e.path("eventType").asString())).toList())
                .singleElement().satisfies(e -> {
                    assertThat(e.path("trackingNo").asString()).isEqualTo("TEST-NEW");
                    assertThat(e.path("mode").asString()).isEqualTo("EXPRESS");
                    assertThat(e.path("occurredAt").isString()).isTrue();
                    assertThat(e.path("orderItemId").asString())
                            .isEqualTo(summary.at("/afterSales/0/lines/0/orderItemId").asString());
                });
        assertThat(summary.at("/afterSales/0/shipping").toString()).doesNotContain("EXCHANGE_RECEIPT");
        assertThat(result.items().getFirst().progress()).isEqualTo("SENT");
        assertThat(result.allowedActions()).containsExactly("DETAIL", "EXCHANGE_RECEIPT");
        assertThatThrownBy(() -> commands.close(sales, order, no, "early", new Closure(5, "")))
                .isInstanceOf(BizException.class);
        assertThat(queries.detail(buyer, order, no).history())
                .filteredOn(e -> "EXCHANGE_SHIP".equals(e.stage()) && Long.valueOf(id).equals(e.itemId()))
                .singleElement().satisfies(e -> assertThat(e.photos()).isEmpty());
        assertThatThrownBy(() -> commands.ship(local, order, no, "again", ship)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> commands.receipt(sales, order, no, "empty", new Receipt(5, id, " ")))
                .isInstanceOf(BizException.class);
        var receipt = new Receipt(5, id, "客户已电话确认");
        assertThatThrownBy(() -> commands.receipt(buyer, order, no, "buyer", receipt)).isInstanceOf(BizException.class);
        commands.receipt(sales, order, no, "confirm", receipt);
        commands.receipt(sales, order, no, "confirm", receipt);
        var signed = queries.detail(sales, order, no);
        assertThat(signed.items().getFirst().progress()).isEqualTo("DONE");
        assertThat(signed.allowedActions()).containsExactly("DETAIL", "CLOSE");
        assertThat(reader.read("trade/orders/" + order).at("/afterSales/0/lines/0/exchangedQty").asInt()).isOne();
        var close = new Closure(6, "换货已签收");
        // 即使已有库存流水及客户签收记录，缺失补发运单或核收依据矛盾时也不能结案。
        jdbc.update("UPDATE aftersale_event SET tracking_no=NULL WHERE aftersale_no=? AND event_type='EXCHANGE_SHIP'", no);
        assertThatThrownBy(() -> commands.close(sales, order, no, "missing-tracking", close))
                .isInstanceOf(BizException.class);
        assertThat(reader.read("trade/orders/" + order).at("/afterSales/0/lines/0/exchangedQty").isNull()).isTrue();
        jdbc.update("UPDATE aftersale_event SET tracking_no='TEST-NEW' WHERE aftersale_no=? AND event_type='EXCHANGE_SHIP'", no);
        jdbc.update("""
                INSERT INTO aftersale_event_item (id,event_id,request_item_id,processed_qty,quality_result)
                SELECT ?,id,?,0,'REJECTED' FROM aftersale_event WHERE aftersale_no=? AND event_type='WAREHOUSE_CHECK'
                """, 47700 + base, id, no);
        assertThat(queries.detail(sales, order, no).allowedActions()).doesNotContain("CLOSE");
        assertThat(reader.read("trade/orders/" + order).at("/afterSales/0/lines/0/exchangedQty").isNull()).isTrue();
        jdbc.update("UPDATE aftersale_event_item SET deleted=1 WHERE id=?", 47700 + base);
        commands.close(sales, order, no, "finish", close);
        commands.close(sales, order, no, "finish", close);
        var closed = queries.detail(sales, order, no);
        assertThat(closed.status()).isEqualTo("COMPLETED");
        assertThat(closed.version()).isEqualTo(7);
        assertThat(closed.allowedActions()).containsExactly("DETAIL");
        assertThat(closed.settlement()).isNull();
        assertThat(closed.history()).filteredOn(e -> "CLOSE".equals(e.stage())).hasSize(1);
        var detail = reader.read("trade/orders/" + order);
        assertThat(detail.get("items").valueStream().filter(row -> row.get("exchangedQty").asInt(0) == 1).count()).isOne();
        assertThat(detail.at("/afterSales/0/workflowStatus").asString()).isEqualTo("COMPLETED");
        assertThat(detail.at("/afterSales/0/shipping").valueStream().map(e -> e.path("eventType").asString()))
                .containsExactlyInAnyOrder("RETURN_SHIP", "EXCHANGE_SHIP", "EXCHANGE_RECEIPT");
        assertThat(detail.at("/afterSales/0/lines/0/exchangedQty").asInt()).isOne();
        assertThat(detail.at("/afterSales/0/lines/0/returnedQty").isNull()).isTrue();
        assertThat(queries.options(buyer, order).items().getFirst().available()).isEqualTo(4);
    }

    private Metadata photo(long uploader) {
        return new Metadata(65, FileStorage.Bucket.PRIVATE, "photo.jpg", "photo.jpg", "image/jpeg",
                100, "test", FileStorage.Uploader.STAFF, uploader, Instant.now());
    }
}
