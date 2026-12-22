package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleCommands;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Apply;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Check;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Closure;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Posting;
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
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import com.rigour.mall.foundation.FileStorage;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.when;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.rigour.mall.usecase.finance.returns.BuyerReturns;
import com.rigour.mall.usecase.finance.returns.SalesReturns;
import com.rigour.mall.usecase.trade.MiniMemberOrders;
import java.math.BigDecimal;

/** 隔离 MySQL 和 Redis。模拟微信到账与验签回执，审核和仓库验收使用实际公共服务。 */
class MiniOrderRefundWorkflowTest extends PaidReturnFixture {
    @Autowired AfterSaleCommands commands;
    @Autowired AfterSaleQueries queries;
    @Autowired StaffPlatform staff;
    @MockitoBean FileStorage files;
    @Autowired SalesReturns refunds;
    @Autowired org.apache.ibatis.session.SqlSessionFactory sqlSessions;
    @Autowired MiniMemberOrders orders;
    @Autowired BuyerReturns buyer;
    @Autowired TransactionTemplate transactions;
    @Autowired StringRedisTemplate tokens;
    private static final String endpoint = "trade/orders/" + order + "/refunds";

    // 仅替换这三条只读语句的取时时刻。回拨一秒不应让同一笔已入账退款在三个入口消失。
    private void verifyPostedRefundAfterClockRegression() {
        String attempt = clockBehind("OrderReturnsMapper.entries", Map.of("orderNo", order));
        assertThat(jdbc.queryForMap(attempt, order)).containsEntry("attempt_status", "SUCCEEDED");
        String history = clockBehind("OrderFinanceReadsMapper.refunds", Map.of("orderNo", order));
        assertThat(jdbc.queryForMap(history, order)).containsEntry("status", "SUCCEEDED");
        String summary = clockBehind("OrderFinanceReadsMapper.refundsOnPage", Map.of("orders", Map.of(1L, order)));
        var result = jdbc.queryForMap(summary, 1L, order);
        assertThat((BigDecimal) result.get("refunded_amount")).isEqualByComparingTo("80");
        assertThat(((Number) result.get("failed")).intValue()).isZero();
    }

    // 仅在只读查询中模拟回拨。缺少轮次或退款主单的写入证据时，必须仍然拒认这份回执。
    private void verifyProcessingClock(String expected) {
        String sql = sqlSessions.getConfiguration().getMappedStatement(
                "com.rigour.mall.finance.internal.OrderReturnsMapper.entries")
                .getBoundSql(Map.of("orderNo", order)).getSql()
                .replace("UTC_TIMESTAMP(6)", "TIMESTAMPADD(SECOND,-1,t.notified_at)");
        assertThat(jdbc.queryForMap(sql, order)).containsEntry("attempt_status", expected);
        for (String proof : List.of("t.updated_at", "f.updated_at")) {
            String incomplete = sql.replace(proof, "TIMESTAMPADD(SECOND,-1,t.notified_at)");
            assertThat(jdbc.queryForMap(incomplete, order).get("attempt_status")).isNull();
        }
    }

    private String clockBehind(String statement, Map<String, ?> parameters) {
        String name = "com.rigour.mall.finance.internal." + statement;
        String query = sqlSessions.getConfiguration().getMappedStatement(name).getBoundSql(parameters).getSql();
        return query.replace("UTC_TIMESTAMP(6)", "TIMESTAMPADD(SECOND,-1,f.refunded_at)");
    }

    @Test
    void paidOrderReturnsOnlyAllocatedGoodsAndDoesNotPayOnApplication() throws Exception {
        var warehouse = paidOrder();
        var items = List.of(new Selection(45401, 1));
        var preview = endpoint + "/estimate";
        assertThat(mini(45102, preview, Map.of("items", items), "foreign").statusCode()).isEqualTo(404);
        assertThat(mini(45102, endpoint, null, "").statusCode()).isEqualTo(404);
        assertThat(mini(45101, preview, Map.of("items", List.of(new Selection(45401, 2))), "more").statusCode()).isEqualTo(409);
        assertThat(mini(45101, preview, Map.of("items", items, "amount", 300), "invalid").statusCode()).isEqualTo(400);
        // 顶层和每一行均有白名单。即使混在合法多行请求中，也不能传入客户端的金额、编号或审核结果。
        for (String field : List.of("amount", "refundAmount", "status", "refundNo", "orderNo", "discountRate")) {
            var forged = List.of(items.getFirst(), Map.of("receiptId", "45402", "quantity", 1, field, "1"));
            assertFieldError(mini(45101, preview, Map.of("items", items, field, "1"), "bad-estimate"),
                    field, "RETURN_LINES_ONLY", "71000230");
            assertFieldError(mini(45101, endpoint, Map.of("reason", "退货", "items", items, "fileIds", List.of(1L),
                    field, "1"), "bad-submit"), field, "RETURN_READ_ONLY_FIELDS", "71000231");
            assertFieldError(mini(45101, preview, Map.of("items", forged), "bad-estimate-line"),
                    field, "RETURN_ITEM_FIELD_INVALID", "71000227");
            assertFieldError(mini(45101, endpoint, Map.of("reason", "退货", "items", forged, "fileIds", List.of(1L)),
                    "bad-submit-line"), field, "RETURN_ITEM_FIELD_INVALID", "71000227");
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
        var owner = new FileStorage.Owner("aftersale_apply", 45201);
        for (long id = 1; id <= 14; id++) {
            when(files.metadata(owner, id)).thenReturn(new FileStorage.Metadata(id, FileStorage.Bucket.PRIVATE,
                    "photo-" + id + ".jpg", "photo.jpg", "image/jpeg", 100, "test", FileStorage.Uploader.CUSTOMER,
                    id == 14 ? 45102 : 45101, Instant.now()));
        }
        for (var invalid : List.of(List.of(), List.of(1, 1), List.of(1,2,3,4,5,6,7,8,9,10,11))) {
            var rejectedPhotos = mini(45101, endpoint, Map.of("reason", "退货", "items", items, "fileIds", invalid),
                    "bad-photos");
            assertThat(rejectedPhotos.statusCode()).isEqualTo(400);
            assertThat(json.readTree(rejectedPhotos.body()).get("detail").asString())
                    .isEqualTo(invalid.size() == 2 ? "请勿重复选择同一张售后照片" : "请上传 1 至 10 张不同的退货凭证照片");
        }
        assertThat(mini(45101, endpoint, Map.of("reason", "退货", "items", items, "fileIds", List.of(14)),
                "other-photo").statusCode()).isEqualTo(404);
        // 两个相邻文件号超过 JavaScript 安全整数范围，必须原样传到文件服务，不能合并或截断。
        long largeFile = 9_007_199_254_740_993L;
        for (long id : List.of(largeFile - 1, largeFile)) {
            when(files.metadata(owner, id)).thenReturn(new FileStorage.Metadata(id, FileStorage.Bucket.PRIVATE,
                    "photo-" + id + ".jpg", "photo.jpg", "image/jpeg", 100, "test", FileStorage.Uploader.CUSTOMER,
                    45102, Instant.now()));
            assertThat(mini(45101, endpoint, Map.of("reason", "退货", "items", items,
                    "fileIds", List.of(Long.toString(id))), "large-photo-" + id).statusCode()).isEqualTo(404);
            org.mockito.Mockito.verify(files).metadata(owner, id);
        }
        var body = Map.of("reason", "退货", "items", items, "fileIds", List.of(1));
        var common = "orders/" + order + "/after-sales";
        var form = new Apply(Type.RETURN_REFUND, "退货", null, items, List.of(1L));
        assertThat(mini(45102, common, form, "foreign").statusCode()).isEqualTo(404);
        var decimal = Map.of("type", "RETURN_REFUND", "reason", "退货",
                "items", List.of(Map.of("receiptId", "45401", "quantity", 1.2)), "fileIds", List.of());
        assertThat(mini(45101, common, decimal, "decimal").statusCode()).isEqualTo(400);
        assertThat(mini(45101, common, Map.of("type", "RETURN_REFUND", "reason", "退货", "items", items,
                "fileIds", List.of(), "refundAmount", 200), "amount").statusCode()).isEqualTo(400);
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX-MISMATCH' WHERE id=45502");
        assertThat(mini(45101, common, form, "apply").statusCode()).isEqualTo(409);
        assertThat(mini(45101, preview, Map.of("items", items), "mismatch").statusCode()).isEqualTo(409);
        assertThat(mini(45101, endpoint, body, "mismatch-apply").statusCode()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM aftersale_request WHERE order_no='DD45201'", Long.class)).isZero();
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX45502' WHERE id=45502");
        var actor = new Actor(staff.access("developer"), "127.0.0.1");
        var sales = AfterSaleAccess.admin(actor, null);
        var local = AfterSaleAccess.admin(actor, warehouse);
        // 模拟试算到提交之间已申请开票。不能保留失败申请、占用数量或产生退款。
        jdbc.update("""
                INSERT INTO finance_invoice_request (id,request_no,user_no,invoice_type,title,total_amount,status)
                VALUES (45603,'KP45603','BUYER45101','VAT_NORMAL','申请后复核',240,'PENDING')
                """);
        jdbc.update("INSERT INTO finance_invoice_order(id,request_no,order_no,applied_amount) VALUES (45604,'KP45603','DD45201',240)");
        assertThat(mini(45101, preview, Map.of("items", items), "invoiced").statusCode()).isEqualTo(409);
        assertThat(mini(45101, endpoint, body, "invoiced-apply").statusCode()).isEqualTo(409);
        var blocked = mini(45101, common, form, "apply");
        assertThat(blocked.statusCode()).isEqualTo(409);
        assertThat(blocked.body()).contains("须先处理关联发票或开票申请");
        var problem = json.readTree(blocked.body());
        assertThat(problem.path("reasonCode").isString()).isTrue();
        assertThat(problem.path("reasonCode").asString()).isEqualTo("72000151");
        assertThat(problem.path("reason").asString()).isEqualTo("REFUND_INVOICE_BLOCKED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM aftersale_request WHERE order_no=?", Long.class, order)).isZero();
        jdbc.update("UPDATE finance_invoice_request SET status='CANCELLED' WHERE id=45603");
        transactions.executeWithoutResult(tx -> {
            fullRefundAfterFailure(sales, local, both);
            tx.setRollbackOnly();
        });
        // 合并申请被驳回后恢复可退数量。原键只能回放，允许新键改成只退 A。
        var rejectedBody = Map.of("reason", "两件合并退货", "items", both, "fileIds", List.of(2,3,4,5,6,7,8,9,10,11));
        var rejected = mini(45101, endpoint, rejectedBody, "both-rejected");
        assertThat(rejected.statusCode()).as(rejected.body()).isEqualTo(201);
        var prior = json.readTree(rejected.body()).get("afterSaleNo").asString();
        assertThat(mini(45101, preview, Map.of("items", items), "occupied").statusCode()).isEqualTo(409);
        commands.review(sales, order, prior, "reject", new Review(1, false, "核对退货范围"));
        assertThat(mini(45101, endpoint, rejectedBody, "both-rejected").body()).isEqualTo(rejected.body());
        assertThatThrownBy(() -> refunds.settle(order, prior)).isInstanceOf(BizException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn", Long.class)).isZero();
        assertThat(mini(45101, preview, Map.of("items", both), "retry").body()).isEqualTo(all.body());
        // 两个入口共用同一提交凭证。前面财务核验失败的申请回滚，成功后跨入口重试只回放原单。
        var first = mini(45101, common, form, "apply");
        assertThat(first.statusCode()).as(first.body()).isEqualTo(201);
        assertThat(mini(45101, endpoint, body, "apply").body()).isEqualTo(first.body());
        assertThat(mini(45101, common, form, "apply").body()).isEqualTo(first.body());
        assertThat(mini(45101, endpoint, body, "again").statusCode()).isEqualTo(409);
        var no = json.readTree(first.body()).get("afterSaleNo").asString();
        assertThatThrownBy(() -> refunds.settle(order, no)).isInstanceOf(BizException.class);
        assertThat(mini(45101, endpoint, null, "").body()).contains("NOT_POSTED");
        assertThat(no).isNotEqualTo(prior);
        commands.review(sales, order, no, "approve", new Review(1, true, null));
        commands.register(AfterSaleAccess.buyer(45101), order, no, "return",
                new Return(2, ReturnMode.PICKUP, null, null, "已交接", List.of()));
        var item = queries.detail(sales, order, no).items().getFirst();
        // 合格入库时发现有效开票申请，保留实收但暂停自动清算。
        jdbc.update("""
                INSERT INTO finance_invoice_request (id,request_no,user_no,invoice_type,title,total_amount,status)
                VALUES (45601,'KP45601','BUYER45101','VAT_NORMAL','测试开票',240,'PENDING')
                """);
        jdbc.update("INSERT INTO finance_invoice_order(id,request_no,order_no,applied_amount) VALUES (45602,'KP45601','DD45201',240)");
        commands.check(local, order, no, "received", new Check(3, item.itemId(), 1, Quality.QUALIFIED, null, List.of()));
        assertThat(queries.detail(sales, order, no).allowedActions()).contains("SETTLE").doesNotContain("CLOSE");
        assertThatThrownBy(() -> commands.settle(sales, order, no, "block", new Posting(4)))
                .isInstanceOf(BizException.class).hasMessageContaining("开票");
        assertThatThrownBy(() -> refunds.settle(order, no)).isInstanceOf(BizException.class).hasMessageContaining("开票");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_return_line", Long.class)).isZero();
        verifyIssuedInvoiceBlocksSettlement(no);
        var version = jdbc.queryForObject("SELECT version FROM trade_order WHERE order_no=?", Long.class, order);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order WHERE order_no=? AND refund_status IS NULL
                    AND refunding_amount IS NULL AND refunded_amount IS NULL
                """, Long.class, order)).isOne();
        commands.settle(sales, order, no, "retry", new Posting(4));
        commands.settle(sales, order, no, "retry", new Posting(4));
        var posted = queries.detail(sales, order, no);
        assertThat(posted.allowedActions()).doesNotContain("SETTLE", "CLOSE");
        assertThat(posted.settlement().status()).isEqualTo("PENDING");
        assertThatThrownBy(() -> commands.close(sales, order, no, "early", new Closure(5, "")))
                .isInstanceOf(BizException.class);
        var task = refunds.settle(order, no);
        assertThat(task.refundNo()).matches("TK[1-9][0-9]+");
        assertThat(task.amount()).isEqualByComparingTo("80");
        assertThat(task.paymentNo()).isEqualTo("ZF45502");
        assertThat(refunds.settle(order, no)).isEqualTo(task);
        assertThat(mini(45101, endpoint, null, "").body()).contains(task.refundNo(), "PENDING");
        progress("PENDING", 80, 0, version + 1);
        assertThatThrownBy(() -> jdbc.update("UPDATE trade_order SET refunded_amount=161 WHERE order_no=?", order))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_trade_order_refund_progress");
        assertThatThrownBy(() -> jdbc.update("UPDATE trade_order SET refund_status='REFUNDED' WHERE order_no=?", order))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_trade_order_refund_progress");
        Instant now = receiptTime(startedAt(task.refundNo(), 1));
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now.plusSeconds(120)))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now.minusSeconds(90)))
                .isInstanceOf(BizException.class);
        jdbc.update("UPDATE finance_payment_txn SET status='RECONCILE_NEEDED' WHERE id=45502");
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now))
                .isInstanceOf(BizException.class);
        jdbc.update("UPDATE finance_payment_txn SET status='SUCCEEDED' WHERE id=45502");
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", BigDecimal.TEN, "WX-R", now))
                .isInstanceOf(BizException.class).hasMessageContaining("回执金额与申请退款金额不一致");
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45503", task.amount(), "WX-R", now))
                .isInstanceOf(BizException.class).hasMessageContaining("回执中的支付单与原付款单不一致");
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX-MISMATCH' WHERE id=45502");
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now))
                .isInstanceOf(BizException.class);
        jdbc.update("UPDATE finance_payment_txn SET channel_txn_no='WX45502' WHERE id=45502");
        progress("PENDING", 80, 0, version + 1);
        jdbc.update("UPDATE finance_payment_txn SET price_version_no=2 WHERE id=45502");
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now))
                .isInstanceOf(BizException.class).hasMessageContaining("成交版本");
        jdbc.update("UPDATE finance_payment_txn SET price_version_no=1 WHERE id=45502");
        // 模拟已有更高的累计退款进度。订单写入受阻时，同事务中已更新的财务流水也要撤回。
        jdbc.update("UPDATE trade_order SET refunded_amount=90 WHERE order_no=?", order);
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now))
                .isInstanceOf(BizException.class).hasMessageContaining("退款进度");
        assertThat(jdbc.queryForObject("SELECT status FROM finance_refund_txn WHERE refund_no=?", String.class,
                task.refundNo())).isEqualTo("PENDING");
        jdbc.update("UPDATE trade_order SET refunded_amount=0 WHERE order_no=?", order);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Runnable confirm = () -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now);
            var concurrent = pool.submit(confirm);
            var replay = pool.submit(confirm);
            concurrent.get(15, TimeUnit.SECONDS);
            replay.get(15, TimeUnit.SECONDS);
        }
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now.plusMillis(1)))
                .isInstanceOf(BizException.class).hasMessageContaining("回执不一致");
        progress("PARTIAL", 0, 80, version + 2);
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R2", now))
                .isInstanceOf(BizException.class);
        assertThat(mini(45101, endpoint, null, "").body()).contains("SUCCEEDED").doesNotContain("WX-R");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn", Long.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT amount FROM finance_return_line", BigDecimal.class)).isEqualByComparingTo("80");
        assertThat(jdbc.queryForObject("SELECT received_amount FROM finance_receivable", BigDecimal.class)).isEqualByComparingTo("240");
        verifyPostedRefundAfterClockRegression();
        // 两份历史回执即使时间相同，也不能接受尚未发生的成功。
        transactions.executeWithoutResult(tx -> {
            var future = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6) + INTERVAL 1 DAY", java.time.LocalDateTime.class);
            jdbc.update("UPDATE finance_refund_txn SET refunded_at=? WHERE refund_no=?", future, task.refundNo());
            jdbc.update("UPDATE finance_order_refund_attempt SET notified_at=? WHERE refund_no=?", future, task.refundNo());
            var invalid = queries.detail(sales, order, no);
            assertThat(invalid.settlement().status()).isEqualTo("REVIEW");
            assertThat(invalid.allowedActions()).doesNotContain("CLOSE");
            assertThatThrownBy(() -> commands.close(sales, order, no, "future", new Closure(5, "")))
                    .isInstanceOf(BizException.class);
            tx.setRollbackOnly();
        });
        assertThat(queries.detail(sales, order, no).settlement().status()).isEqualTo("REFUNDED");
        commands.close(sales, order, no, "closed", new Closure(5, "原路退款已核实"));
        assertThat(queries.detail(sales, order, no).status()).isEqualTo("COMPLETED");
        // A 已退，不能再次申请。B 只能按原成交 160 元处理，仓库拒收时不产生第二笔退款。
        assertThat(mini(45101, preview, Map.of("items", items), "returned").statusCode()).isEqualTo(409);
        var onlyB = List.of(second);
        var rest = mini(45101, preview, Map.of("items", onlyB), "rest");
        assertThat(rest.statusCode()).as(rest.body()).isEqualTo(200);
        assertThat(json.readTree(rest.body()).get("refundAmount").asDouble()).isEqualTo(160);
        var next = mini(45101, endpoint, Map.of("items", onlyB, "reason", "单退 B", "fileIds", List.of(12)), "apply-b");
        assertThat(next.statusCode()).as(next.body()).isEqualTo(201);
        var nextNo = json.readTree(next.body()).get("afterSaleNo").asString();
        commands.review(sales, order, nextNo, "approve-b", new Review(1, true, null));
        commands.register(AfterSaleAccess.buyer(45101), order, nextNo, "return-b",
                new Return(2, ReturnMode.PICKUP, null, null, "已交接", List.of()));
        var nextLine = queries.detail(sales, order, nextNo).items().getFirst();
        // 同一份待验收数据分别验证累计超额、全退和拒收，分支间回滚。
        var accepted = new Check(3, nextLine.itemId(), 1, Quality.QUALIFIED, null, List.of());
        transactions.executeWithoutResult(tx -> {
            commands.check(local, order, nextNo, "accepted-b", accepted);
            var secondTask = refunds.settle(order, nextNo);
            // 订单总额 240。即使第二笔回执本身正确，历史实退异常变为 81 也不得继续落账。
            jdbc.update("UPDATE finance_refund_txn SET refund_amount=81 WHERE refund_no=?", task.refundNo());
            jdbc.update("UPDATE finance_after_sale_adjustment SET amount=81 WHERE refund_no=?", task.refundNo());
            var time = receiptTime(startedAt(secondTask.refundNo(), 1));
            assertThatThrownBy(() -> refunds.confirm(order, secondTask.refundNo(), "ZF45502", secondTask.amount(),
                    "WX-RB", time)).isInstanceOf(BizException.class).hasMessageContaining("累计退款超过原实收");
            tx.setRollbackOnly();
        });
        transactions.executeWithoutResult(tx -> {
            commands.check(local, order, nextNo, "accepted-b", accepted);
            var secondTask = refunds.settle(order, nextNo);
            assertThat(secondTask.amount()).isEqualByComparingTo("160");
            assertThat(secondTask.refundNo()).isNotEqualTo(task.refundNo());
            progress("PENDING", 160, 80, version + 3);
            var time = receiptTime(startedAt(secondTask.refundNo(), 1));
            refunds.confirm(order, secondTask.refundNo(), "ZF45502", secondTask.amount(), "WX-RB", time);
            refunds.confirm(order, task.refundNo(), "ZF45502", task.amount(), "WX-R", now);
            progress("REFUNDED", 0, 240, version + 4);
            assertThat(jdbc.queryForObject("SELECT SUM(refund_amount) FROM finance_refund_txn WHERE status='SUCCEEDED'",
                    BigDecimal.class)).isEqualByComparingTo("240");
            tx.setRollbackOnly();
        });
        progress("PARTIAL", 0, 80, version + 2);
        var refused = new Check(3, nextLine.itemId(), 0, Quality.REJECTED, "退回商品不符", List.of());
        commands.check(local, order, nextNo, "refused", refused);
        commands.check(local, order, nextNo, "refused", refused);
        assertThatThrownBy(() -> refunds.settle(order, nextNo)).isInstanceOf(BizException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn", Long.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM finance_return_line", BigDecimal.class)).isEqualByComparingTo("80");
    }

    /** 模拟票务侧登记及红冲，同一验收单仅在原票足额冲回后方可进入实际退款流程。 */
    private void verifyIssuedInvoiceBlocksSettlement(String no) {
        jdbc.update("UPDATE finance_invoice_request SET status='ISSUED' WHERE id=45601");
        assertThatThrownBy(() -> refunds.settle(order, no)).isInstanceOf(BizException.class).hasMessageContaining("开票");
        jdbc.update("""
                INSERT INTO finance_invoice_document(id,request_no,doc_type,invoice_no,amount)
                VALUES (45605,'KP45601','BLUE','FP45605',240)
                """);
        // 即使尚未同步蓝票逐单分摊，也不能先行退款。
        assertThatThrownBy(() -> refunds.settle(order, no)).isInstanceOf(BizException.class).hasMessageContaining("开票");
        jdbc.update("""
                INSERT INTO finance_invoice_document_order(id,invoice_no,order_no,allocated_amount)
                VALUES (45606,'FP45605','DD45201',240)
                """);
        assertThatThrownBy(() -> refunds.settle(order, no)).isInstanceOf(BizException.class).hasMessageContaining("开票");
        jdbc.update("UPDATE finance_invoice_order SET deleted=1 WHERE request_no='KP45601'");
        assertThatThrownBy(() -> refunds.settle(order, no)).isInstanceOf(BizException.class).hasMessageContaining("开票");
        jdbc.update("UPDATE finance_invoice_order SET deleted=0 WHERE request_no='KP45601'");
        jdbc.update("UPDATE finance_invoice_document SET status='RED_REVERSED' WHERE id=45605");
        assertThatThrownBy(() -> refunds.settle(order, no)).isInstanceOf(BizException.class).hasMessageContaining("开票");
        jdbc.update("""
                INSERT INTO finance_invoice_document(id,request_no,doc_type,invoice_no,amount,red_for_invoice_no)
                VALUES (45607,'KP45601','RED','FP45607',-80,'FP45605')
                """);
        assertThatThrownBy(() -> refunds.settle(order, no)).isInstanceOf(BizException.class).hasMessageContaining("开票");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_return_line", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn", Long.class)).isZero();
        jdbc.update("UPDATE finance_invoice_document SET amount=-240 WHERE id=45607");
    }

    /** 用本轮持久化时间验证回执下界，避免把另一条语句的取时当作任务开始时间。 */
    private Instant startedAt(String refundNo, int attempt) {
        return jdbc.queryForObject("""
                SELECT created_at FROM finance_order_refund_attempt
                WHERE refund_no=? AND attempt_no=? AND deleted=0
                """, java.time.LocalDateTime.class, refundNo, attempt).toInstant(java.time.ZoneOffset.UTC);
    }

    private Instant databaseNow() {
        return jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", java.time.LocalDateTime.class)
                .toInstant(java.time.ZoneOffset.UTC);
    }

    /** 隔离容器校时曾回拨约 0.8 秒。仅轮询数据库时钟，不重发回执或改变回执的微秒边界。 */
    private Instant receiptTime(Instant at) {
        await().alias("数据库时钟须稳定越过退款回执时间").pollInSameThread()
                .pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(50)).atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(databaseNow()).isAfterOrEqualTo(at.plusSeconds(1)));
        return at;
    }

    private void fullRefundAfterFailure(AfterSaleAccess sales, AfterSaleAccess local, List<Selection> both) {
        var no = buyer.apply(45101, order, "full", new Apply(Type.RETURN_REFUND, "全退", null, both, List.of())).afterSaleNo();
        commands.review(sales, order, no, "review-all", new Review(1, true, null));
        commands.register(AfterSaleAccess.buyer(45101), order, no, "return-all",
                new Return(2, ReturnMode.PICKUP, null, null, "已交接", List.of()));
        int checkVersion = 3;
        for (var line : queries.detail(sales, order, no).items()) {
            commands.check(local, order, no, "received-" + line.itemId(),
                    new Check(checkVersion++, line.itemId(), 1, Quality.QUALIFIED, null, List.of()));
        }
        long version = jdbc.queryForObject("SELECT version FROM trade_order WHERE order_no=?", Long.class, order);
        var task = refunds.settle(order, no);
        var original = task.attempt();
        assertThat(task.amount()).isEqualByComparingTo("240");
        progress("PENDING", 240, 0, version + 1);
        var start = startedAt(task.refundNo(), 1);
        // 模拟受理晚于申请 2 毫秒，单独校验申请前与申请后但早于受理的两种回执。
        var accepted = receiptTime(start.plusMillis(2));
        assertThatThrownBy(() -> refunds.processing(original, null))
                .isInstanceOf(BizException.class).hasMessageContaining("缺少处理时间");
        assertThatThrownBy(() -> refunds.processing(original, start.minusNanos(1000)))
                .isInstanceOf(BizException.class).hasMessageContaining("早于本次退款申请时间");
        assertThatThrownBy(() -> refunds.processing(original, databaseNow().plusSeconds(3600)))
                .isInstanceOf(BizException.class).hasMessageContaining("晚于系统当前时间");
        progress("PENDING", 240, 0, version + 1);
        refunds.processing(original, accepted);
        verifyProcessingClock("PROCESSING");
        refunds.processing(original, accepted);
        assertThat(buyer.progress(45101, order).getFirst().settlementStatus()).isEqualTo("PROCESSING");
        progress("PENDING", 240, 0, version + 2);
        assertThatThrownBy(() -> refunds.retry(original)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> refunds.fail(original, "REJECTED", accepted.minusMillis(1)))
                .isInstanceOf(BizException.class).hasMessageContaining("早于上次退款回执时间");
        var failed = receiptTime(databaseNow());
        refunds.fail(original, "REJECTED", failed);
        verifyProcessingClock("FAILED");
        refunds.fail(original, "REJECTED", failed);
        verifyProcessingClock("FAILED");
        assertThatThrownBy(() -> refunds.fail(original, "OTHER", failed)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> refunds.confirm(original, "WX-OLD", failed)).isInstanceOf(BizException.class);
        assertThat(refunds.settle(order, no).status()).isEqualTo("FAILED");
        assertThat(buyer.progress(45101, order).getFirst().settlementStatus()).isEqualTo("FAILED");
        progress("FAILED", 0, 0, version + 3);
        var retry = refunds.retry(original);
        assertThat(refunds.retry(original)).isEqualTo(retry);
        assertThat(retry.refundNo()).isEqualTo(task.refundNo());
        assertThat(retry.attemptNo()).isEqualTo(2);
        assertThat(refunds.settle(order, no)).isEqualTo(retry);
        assertThatThrownBy(() -> refunds.fail(original, "REJECTED", failed))
                .isInstanceOf(BizException.class).hasMessageContaining("退款已进入其他轮次");
        assertThatThrownBy(() -> refunds.confirm(order, task.refundNo(), task.paymentNo(), task.amount(), "WX-OLD", databaseNow()))
                .isInstanceOf(BizException.class).hasMessageContaining("退款已进入其他轮次");
        progress("PENDING", 240, 0, version + 4);
        var time = receiptTime(startedAt(task.refundNo(), 2));
        assertThatThrownBy(() -> refunds.confirm(retry.attempt(), "WX-ALL", time.minusNanos(1000)))
                .isInstanceOf(BizException.class).hasMessageContaining("早于本次退款申请时间");
        refunds.confirm(retry.attempt(), "WX-ALL", time);
        refunds.confirm(retry.attempt(), "WX-ALL", time);
        assertThatThrownBy(() -> refunds.fail(retry.attempt(), "REJECTED", databaseNow())).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> refunds.processing(retry.attempt(), time)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> refunds.retry(retry.attempt())).isInstanceOf(BizException.class);
        assertThat(refunds.retry(original).status()).isEqualTo("COMPLETED");
        progress("REFUNDED", 0, 240, version + 5);
        assertThat(jdbc.queryForList("""
                SELECT status FROM finance_order_refund_attempt WHERE refund_no=? ORDER BY attempt_no
                """, String.class, task.refundNo())).containsExactly("FAILED", "SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn WHERE order_no=?", Long.class, order)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_return_line WHERE order_no=?", Long.class, order)).isEqualTo(2);
    }

    private void progress(String status, int pending, int refunded, long version) {
        var detail = orders.detail(45101, order);
        assertThat(detail.canCancel()).isFalse();
        assertThat(detail.refundStatus()).isEqualTo(status);
        assertThat(detail.refundingAmount()).isEqualByComparingTo(String.valueOf(pending));
        assertThat(detail.refundedAmount()).isEqualByComparingTo(String.valueOf(refunded));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order WHERE order_no=? AND status='COMPLETED'
                  AND paid_at IS NOT NULL AND payable_amount=240 AND goods_amount=300 AND discount_amount=60
                  AND refund_status=? AND refunding_amount=? AND refunded_amount=? AND version=?
                """, Long.class, order, status, pending, refunded, version)).as(status).isOne();
    }

    private void assertFieldError(HttpResponse<String> response, String field, String reason, String reasonCode) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        var problem = json.readTree(response.body());
        assertThat(problem.path("code").asString()).isEqualTo("INVALID_PARAMETER");
        assertThat(problem.path("reason").asString()).isEqualTo(reason);
        assertThat(problem.path("reasonCode").asString()).isEqualTo(reasonCode);
        assertThat(problem.at("/errors/0/field").asString()).isEqualTo(field);
        assertThat(problem.path("traceId").asString()).isNotBlank().isEqualTo(response.headers().firstValue("X-Trace-Id").orElseThrow());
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
