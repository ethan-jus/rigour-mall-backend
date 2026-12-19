package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleCommands;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Check;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Quality;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Return;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.ReturnMode;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Review;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Selection;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Type;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.rigour.mall.usecase.finance.ledger.CashPaymentSettlement;
import com.rigour.mall.usecase.finance.returns.SalesReturns;
import java.math.BigDecimal;

/** 隔离 MySQL 和 Redis。模拟微信到账与验签回执，审核和仓库验收使用实际公共服务。 */
class MiniOrderRefundWorkflowTest extends AdminHttpTestSupport {
    @Autowired AfterSaleCommands commands;
    @Autowired AfterSaleQueries queries;
    @Autowired StaffPlatform staff;
    @Autowired SalesReturns refunds;
    @Autowired CashPaymentSettlement cash;
    @Autowired StringRedisTemplate tokens;
    private static final String order = "DD45201";
    private static final String endpoint = "trade/orders/" + order + "/refunds";
    private final Browser admin = new Browser();

    @Test
    void paidOrderReturnsOnlyAllocatedGoodsAndDoesNotPayOnApplication() throws Exception {
        admin.login("developer", BOOTSTRAP, 200);
        jdbc.update("""
                INSERT INTO identity_user (id,user_no,display_name)
                VALUES (45101,'BUYER45101','测试买家'),(45102,'OTHER45102','其他用户')
                """);
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,
                    discount_amount,payable_amount,status,created_at,paid_at,completed_at,current_price_version_no,freight_amount)
                VALUES (45201,'DD45201','PERSONAL','CASH','BUYER45101',300,60,240,'COMPLETED',
                    UTC_TIMESTAMP()-INTERVAL 1 MINUTE,UTC_TIMESTAMP(),UTC_TIMESTAMP(),1,0)
                """);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (45202,'DD45201',1,'SYSTEM_QUOTE',300,0.8,240)
                """);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,sku_spec_snapshot,
                    ordered_qty,shipped_qty,accepted_qty,unit_price,sale_quantity,line_discount_amount,line_payable_amount)
                VALUES (45301,'DD45201','ZS41001','CHECK-A','CHECK-A','商品A','标准装',1,1,1,100,1,20,80),
                       (45302,'DD45201','ZS41002','CHECK-B','CHECK-B','商品B','标准装',1,1,1,200,1,40,160)
                """);
        jdbc.update("INSERT INTO finance_receivable(id,receivable_no,order_no,receivable_amount) VALUES (45501,'AR45501','DD45201',240)");
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                VALUES(45502,'ZF45502','DD45201','WECHAT','WX45502',240,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 10 SECOND,1)
                """);
        assertThat(cash.settle(order, "WX45502")).isTrue();
        var warehouse = warehouse(admin, "退货验收仓").get("id").asLong();
        seed(45401, warehouse, 45301, 8101, "CHECK-A");
        seed(45402, warehouse, 45302, 8102, "CHECK-B");
        var items = List.of(new Selection(45401, 1));
        var preview = endpoint + "/estimate";
        assertThat(mini(45102, preview, Map.of("items", items), "foreign").statusCode()).isEqualTo(404);
        assertThat(mini(45102, endpoint, null, "").statusCode()).isEqualTo(404);
        assertThat(mini(45101, preview, Map.of("items", List.of(new Selection(45401, 2))), "more").statusCode()).isEqualTo(409);
        assertThat(mini(45101, preview, Map.of("items", items, "amount", 300), "invalid").statusCode()).isEqualTo(400);
        // 顶层和每一行均有白名单。即使混在合法多行请求中，也不能传入客户端的金额、编号或审核结果。
        for (String field : List.of("amount", "refundAmount", "status", "refundNo", "orderNo", "discountRate")) {
            var forged = List.of(items.getFirst(), Map.of("receiptId", "45402", "quantity", 1, field, "1"));
            assertThat(mini(45101, preview, Map.of("items", forged), "bad-estimate").statusCode()).as(field).isEqualTo(400);
            assertThat(mini(45101, endpoint, Map.of("reason", "退货", "items", forged, "fileIds", List.of()),
                    "bad-submit").statusCode()).as(field).isEqualTo(400);
        }
        for (Object quantity : List.of("1", 1.1, 0, -1, 2147483648L)) {
            var invalid = List.of(Map.of("receiptId", "45401", "quantity", quantity));
            assertThat(mini(45101, preview, Map.of("items", invalid), "bad-qty").statusCode()).isEqualTo(400);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM aftersale_request WHERE order_no='DD45201'", Long.class)).isZero();
        var quote = mini(45101, preview, Map.of("items", items), "estimate");
        assertThat(quote.statusCode()).as(quote.body()).isEqualTo(200);
        assertThat(json.readTree(quote.body()).path("refundAmount").asDouble()).isEqualTo(80);
        // 同一订单两次配送。选中顺序不影响原成交行分摊，重复行不能重复计价。
        var second = new Selection(45402, 1);
        var both = List.of(second, items.getFirst());
        var all = mini(45101, preview, Map.of("items", both), "both");
        assertThat(all.statusCode()).as(all.body()).isEqualTo(200);
        assertThat(json.readTree(all.body()).get("refundAmount").asDouble()).isEqualTo(240);
        assertThat(json.readTree(all.body()).get("items").size()).isEqualTo(2);
        assertThat(mini(45101, preview, Map.of("items", List.of(second, second)), "duplicate").statusCode()).isEqualTo(409);
        var body = Map.of("reason", "退货", "items", items, "fileIds", List.of());
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX-MISMATCH' WHERE id=45502");
        assertThat(mini(45101, preview, Map.of("items", items), "mismatch").statusCode()).isEqualTo(409);
        assertThat(mini(45101, endpoint, body, "mismatch-apply").statusCode()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM aftersale_request WHERE order_no='DD45201'", Long.class)).isZero();
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX45502' WHERE id=45502");
        var actor = new Actor(staff.access("developer"), "127.0.0.1");
        var sales = AfterSaleAccess.admin(actor, null);
        var local = AfterSaleAccess.admin(actor, warehouse);
        // 合并申请被驳回后恢复可退数量。原键只能回放，允许新键改成只退 A。
        var rejectedBody = Map.of("reason", "两件合并退货", "items", both, "fileIds", List.of());
        var rejected = mini(45101, endpoint, rejectedBody, "both-rejected");
        assertThat(rejected.statusCode()).as(rejected.body()).isEqualTo(201);
        var prior = json.readTree(rejected.body()).get("afterSaleNo").asString();
        assertThat(mini(45101, preview, Map.of("items", items), "occupied").statusCode()).isEqualTo(409);
        commands.review(sales, order, prior, "reject", new Review(1, false, "核对退货范围"));
        assertThat(mini(45101, endpoint, rejectedBody, "both-rejected").body()).isEqualTo(rejected.body());
        assertThatThrownBy(() -> refunds.settle(order, prior)).isInstanceOf(BizException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn", Long.class)).isZero();
        assertThat(mini(45101, preview, Map.of("items", both), "retry").body()).isEqualTo(all.body());
        var first = mini(45101, endpoint, body, "apply");
        assertThat(first.statusCode()).as(first.body()).isEqualTo(201);
        assertThat(mini(45101, endpoint, body, "apply").body()).isEqualTo(first.body());
        assertThat(mini(45101, endpoint, body, "again").statusCode()).isEqualTo(409);
        var no = json.readTree(first.body()).get("afterSaleNo").asString();
        assertThatThrownBy(() -> refunds.settle(order, no)).isInstanceOf(BizException.class);
        assertThat(mini(45101, endpoint, null, "").body()).contains("NOT_POSTED");
        assertThat(no).isNotEqualTo(prior);
        commands.review(sales, order, no, "approve", new Review(1, true, null));
        commands.register(AfterSaleAccess.buyer(45101), order, no, "return",
                new Return(2, ReturnMode.PICKUP, null, null, "已交接", List.of()));
        var item = queries.detail(sales, order, no).items().getFirst();
        commands.check(local, order, no, "received", new Check(3, item.itemId(), 1, Quality.QUALIFIED, null, List.of()));
        // 验收后才发现同一订单已关联有效开票申请时，整笔暂停结算。
        jdbc.update("""
                INSERT INTO finance_invoice_request (id,request_no,user_no,invoice_type,title,total_amount,status)
                VALUES (45601,'KP45601','BUYER45101','VAT_NORMAL','测试开票',240,'PENDING')
                """);
        jdbc.update("INSERT INTO finance_invoice_order(id,request_no,order_no,applied_amount) VALUES (45602,'KP45601','DD45201',240)");
        assertThatThrownBy(() -> refunds.settle(order, no)).isInstanceOf(BizException.class).hasMessageContaining("开票");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_return_line", Long.class)).isZero();
        jdbc.update("UPDATE finance_invoice_request SET status='CANCELLED' WHERE id=45601");
        var task = refunds.settle(order, no);
        assertThat(task.refundNo()).matches("TK[1-9][0-9]+");
        assertThat(task.amount()).isEqualByComparingTo("80");
        assertThat(task.paymentNo()).isEqualTo("ZF45502");
        assertThat(refunds.settle(order, no)).isEqualTo(task);
        assertThat(mini(45101, endpoint, null, "").body()).contains(task.refundNo(), "PENDING");
        // 和落账 SQL 使用同一 UTC 时钟，宿主机和容器之间可能有时差。
        Instant now = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", java.time.LocalDateTime.class)
                .toInstant(java.time.ZoneOffset.UTC);
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now.plusSeconds(120)))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now.minusSeconds(90)))
                .isInstanceOf(BizException.class);
        jdbc.update("UPDATE finance_payment_txn SET status='RECONCILE_NEEDED' WHERE id=45502");
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now))
                .isInstanceOf(BizException.class);
        jdbc.update("UPDATE finance_payment_txn SET status='SUCCEEDED' WHERE id=45502");
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", BigDecimal.TEN, "WX-R", now))
                .isInstanceOf(BizException.class);
        refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now);
        refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now);
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R2", now))
                .isInstanceOf(BizException.class);
        assertThat(mini(45101, endpoint, null, "").body()).contains("SUCCEEDED").doesNotContain("WX-R");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn", Long.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT amount FROM finance_return_line", BigDecimal.class)).isEqualByComparingTo("80");
        assertThat(jdbc.queryForObject("SELECT received_amount FROM finance_receivable", BigDecimal.class)).isEqualByComparingTo("240");
        // A 已退，不能再次申请。B 只能按原成交 160 元处理，仓库拒收时不产生第二笔退款。
        assertThat(mini(45101, preview, Map.of("items", items), "returned").statusCode()).isEqualTo(409);
        var onlyB = List.of(second);
        var rest = mini(45101, preview, Map.of("items", onlyB), "rest");
        assertThat(rest.statusCode()).as(rest.body()).isEqualTo(200);
        assertThat(json.readTree(rest.body()).get("refundAmount").asDouble()).isEqualTo(160);
        var next = mini(45101, endpoint, Map.of("items", onlyB, "reason", "单退 B", "fileIds", List.of()), "apply-b");
        assertThat(next.statusCode()).as(next.body()).isEqualTo(201);
        var nextNo = json.readTree(next.body()).get("afterSaleNo").asString();
        commands.review(sales, order, nextNo, "approve-b", new Review(1, true, null));
        commands.register(AfterSaleAccess.buyer(45101), order, nextNo, "return-b",
                new Return(2, ReturnMode.PICKUP, null, null, "已交接", List.of()));
        var nextLine = queries.detail(sales, order, nextNo).items().getFirst();
        var refused = new Check(3, nextLine.itemId(), 0, Quality.REJECTED, "退回商品不符", List.of());
        commands.check(local, order, nextNo, "refused", refused);
        commands.check(local, order, nextNo, "refused", refused);
        assertThatThrownBy(() -> refunds.settle(order, nextNo)).isInstanceOf(BizException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn", Long.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM finance_return_line", BigDecimal.class)).isEqualByComparingTo("80");
    }

    private void seed(int id, long warehouse, int source, int sku, String code) {
        String no = "QA-SHIP-" + id;
        jdbc.update("""
                INSERT INTO supply_fulfillment_task (id,task_no,order_no,warehouse_id,status)
                VALUES (?,?,?,?,'SHIPPED')
                """, id, "QA-TASK-" + id, order, warehouse);
        jdbc.update("""
                INSERT INTO supply_fulfillment_line
                    (id,task_id,item_kind,source_line_id,sku_id,sku_code,product_name,quantity,shipped_qty)
                VALUES (?,?,'SALE',?,?,?,'退货商品',1,1)
                """, id, id, source, sku, code);
        jdbc.update("""
                INSERT INTO supply_shipment (id,shipment_no,task_id,order_no,warehouse_id,status,shipped_at)
                VALUES (?,?,?,?,?,'SHIPPED',UTC_TIMESTAMP())
                """, id, no, id, order, warehouse);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id,shipment_id,order_item_id,order_gift_id,sku_id,is_gift,shipped_qty)
                VALUES (?,?,?,NULL,?,0,1)
                """, id, id, source, sku);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance
                    (id,order_no,shipment_no,acceptance_no,accept_mode,confirmer_id,accepted_at)
                VALUES (?,?,?,?,'BUYER_CONFIRM',?,UTC_TIMESTAMP())
                """, id, order, no, "QA-RECEIPT-" + id, 45101);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance_item (id,acceptance_id,order_item_id,item_kind,accepted_qty)
                VALUES (?,?,?,'SALE',1)
                """, id, id, source);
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

}
