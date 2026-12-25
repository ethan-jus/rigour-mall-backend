package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleCommands;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Apply;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Check;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Quality;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Return;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.ReturnMode;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Review;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Selection;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Type;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation.Receipt;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation.State;
import com.rigour.mall.usecase.finance.returns.SalesReturns;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
import com.rigour.mall.usecase.aftersale.FinancePostingRecovery;
import com.rigour.mall.usecase.finance.returns.BuyerReturns;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ReturnPostingRecoveryWorkflowTest extends PaidReturnFixture {
    @Autowired OrderReturns accounts;
    @Autowired PlatformTransactionManager transactions;
    @Autowired AfterSaleCommands commands;
    @Autowired AfterSaleQueries queries;
    @Autowired StaffPlatform staff;
    @Autowired FinancePostingRecovery recovery;
    @Autowired BuyerReturns buyer;
    @Autowired SalesReturns salesReturns;
    @Autowired RefundReconciliation refunds;
    @MockitoBean RefundReconciliation.Channel channel;

    @Test
    void giftHasNoCashShareAndFailedPostingSurvivesInspectionReplay() throws Exception {
        var warehouse = paidOrder();
        var actor = new Actor(staff.access("developer"), "127.0.0.1");
        var sales = AfterSaleAccess.admin(actor, null);
        var local = AfterSaleAccess.admin(actor, warehouse);
        // 赠品与实购同一 SKU，原满 300 元赠一件。门槛只读取已冻结版本。
        jdbc.update("""
                INSERT INTO trade_order_gift (id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,delivered_qty,
                    sale_unit,sale_quantity,pieces_per_box,promotion_snapshot)
                VALUES(45303,'DD45201','MZ45303','CHECK-A','赠品',1,1,'SINGLE',1,1,
                    '{"ruleNo":"MZ45303","ruleType":"DEFAULT_GIFT","minOrderAmount":300,"version":2,
                      "ruleId":45303,"gift":{"skuCode":"CHECK-A","quantity":1,"packQty":1,"unitMode":"SINGLE",
                      "baseUnit":"件","skuId":8101,"skuVersion":1,"productId":8110}}')
                """);
        seed(45403, warehouse, 45303, 8101, "CHECK-A");
        jdbc.update("UPDATE supply_fulfillment_line SET item_kind='GIFT' WHERE id=45403");
        jdbc.update("UPDATE supply_shipment_item SET order_item_id=NULL,order_gift_id=45303,is_gift=1 WHERE id=45403");
        jdbc.update("UPDATE trade_delivery_acceptance_item SET item_kind='GIFT' WHERE id=45403");
        // 同规格另一个赠品未回收，实购清算和售后结案仍需正常完成。
        jdbc.update("""
                INSERT INTO trade_order_gift (id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,delivered_qty,
                    sale_unit,sale_quantity,pieces_per_box,promotion_snapshot)
                VALUES(45304,'DD45201','MZ45304','CHECK-A','未回赠品',1,1,'SINGLE',1,1,
                    '{"ruleNo":"MZ45304","ruleType":"DEFAULT_GIFT","minOrderAmount":300,"version":2,
                      "ruleId":45304,"gift":{"skuCode":"CHECK-A","quantity":1,"packQty":1,"unitMode":"SINGLE",
                      "baseUnit":"件","skuId":8101,"skuVersion":1,"productId":8110}}')
                """);
        seed(45404, warehouse, 45304, 8101, "CHECK-A");
        jdbc.update("UPDATE supply_fulfillment_line SET item_kind='GIFT' WHERE id=45404");
        jdbc.update("UPDATE supply_shipment_item SET order_item_id=NULL,order_gift_id=45304,is_gift=1 WHERE id=45404");
        jdbc.update("UPDATE trade_delivery_acceptance_item SET item_kind='GIFT' WHERE id=45404");
        var gift = new Selection(45403, 1);
        var lines = List.of(new Selection(45401, 1), gift);
        assertThatThrownBy(() -> commands.apply(sales, order, "gift",
                new Apply(Type.RETURN_REFUND, "仅赠品", null, List.of(gift), List.of())))
                .isInstanceOf(BizException.class).hasMessageContaining("实购商品");
        var quote = buyer.estimate(45101, order, lines);
        assertThat(quote.items()).hasSize(1);
        assertThat(quote.refundAmount()).isEqualByComparingTo("80");
        var no = commands.apply(sales, order, "both", new Apply(Type.RETURN_REFUND, "退货", null, lines, List.of())).afterSaleNo();
        commands.review(sales, order, no, "approve", new Review(1, true, null));
        commands.register(sales, order, no, "return", new Return(2, ReturnMode.PICKUP, null, null, "已交接", List.of()));
        var items = queries.detail(sales, order, no).items();
        // 先收赠品不能触发实购清算。明确按行类型定位，避免依赖查询顺序。
        var giftLine = items.stream().filter(i -> "GIFT".equals(i.goods().itemKind())).findFirst().orElseThrow();
        var saleLine = items.stream().filter(i -> "SALE".equals(i.goods().itemKind())).findFirst().orElseThrow();
        commands.check(local, order, no, "first", new Check(3, giftLine.itemId(), 1, Quality.QUALIFIED, null, List.of()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_return_posting", Long.class)).isZero();
        var form = new Check(4, saleLine.itemId(), 1, Quality.QUALIFIED, null, List.of());
        jdbc.execute("ALTER TABLE finance_refund_txn ADD CONSTRAINT qa_abort CHECK (refund_no IS NULL)");
        try {
            var result = commands.check(local, order, no, "last", form);
            assertThat(commands.check(local, order, no, "last", form)).isEqualTo(result);
            assertThat(queries.detail(sales, order, no).items()).allMatch(i -> i.stockReceived() && i.received() == 1);
            runDue();
            assertThat(jdbc.queryForObject("SELECT retries FROM finance_return_posting WHERE status='WAITING'", Integer.class)).isOne();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_return_line", Long.class)).isZero();
        } finally {
            jdbc.execute("ALTER TABLE finance_refund_txn DROP CHECK qa_abort");
        }
        runDue();
        recovery.run();
        assertThat(jdbc.queryForObject("SELECT status FROM finance_return_posting", String.class)).isEqualTo("POSTED");
        assertThat(jdbc.queryForObject("SELECT refund_amount FROM finance_refund_txn", BigDecimal.class)).isEqualByComparingTo("80");
        assertThat(jdbc.queryForObject("SELECT item_id FROM finance_return_line", Long.class)).isEqualTo(45301L);
        assertThat(jdbc.queryForObject("SELECT refunding_amount FROM trade_order WHERE order_no=?", BigDecimal.class, order))
                .isEqualByComparingTo("80");
        var detail = admin.read("trade/orders/" + order);
        assertThat(detail.at("/payment/paidAt").isString()).isTrue();
        assertThat(detail.get("items").valueStream().filter(row -> "GIFT".equals(row.get("itemKind").asString()))
                .allMatch(row -> row.get("returnedQty").isNull())).isTrue();
        var reviews = detail.get("giftReviews");
        assertThat(reviews.size()).isEqualTo(2);
        assertThat(reviews.valueStream().map(g -> g.get("toRecover").asInt() + "/" + g.get("recovered").asInt()))
                .containsExactlyInAnyOrder("0/1", "1/0");
        var attempt = salesReturns.settle(order, no).attempt();
        var now = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", java.time.LocalDateTime.class)
                .toInstant(java.time.ZoneOffset.UTC);
        when(channel.query(attempt)).thenThrow(new IllegalStateException("timeout"))
                .thenReturn(new Receipt(attempt, State.UNKNOWN, null, null))
                .thenReturn(new Receipt(attempt, State.NOT_FOUND, null, null))
                .thenReturn(new Receipt(attempt, State.SUCCEEDED, "WX-RECOVER", now));
        when(channel.submit(attempt)).thenThrow(new IllegalStateException("channel accepted but response lost"));
        refunds.reconcile();
        refunds.reconcile();
        verify(channel, never()).submit(attempt);
        refunds.reconcile();
        assertThat(salesReturns.settle(order, no).status()).isEqualTo("PENDING");
        refunds.reconcile();
        refunds.reconcile();
        verify(channel).submit(attempt);
        salesReturns.confirm(attempt, "WX-RECOVER", now);
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM trade_order WHERE order_no=?", BigDecimal.class, order))
                .isEqualByComparingTo("80");
        assertThat(jdbc.queryForObject("SELECT status FROM finance_refund_txn", String.class)).isEqualTo("SUCCEEDED");
        commands.close(sales, order, no, "closed", new com.rigour.mall.usecase.aftersale.AfterSaleForms.Closure(5, "结案"));

        // 同订单第二笔退货反向验收。另一实购行先收齐，尚未回收的赠品不能延迟实退。
        var rest = List.of(new Selection(45402, 1), new Selection(45404, 1));
        var second = commands.apply(sales, order, "rest",
                new Apply(Type.RETURN_REFUND, "剩余商品退货", null, rest, List.of())).afterSaleNo();
        commands.review(sales, order, second, "approve-rest", new Review(1, true, null));
        commands.register(sales, order, second, "return-rest",
                new Return(2, ReturnMode.PICKUP, null, null, "已交接", List.of()));
        var pending = queries.detail(sales, order, second).items();
        var purchase = pending.stream().filter(i -> "SALE".equals(i.goods().itemKind())).findFirst().orElseThrow();
        var remainingGift = pending.stream().filter(i -> "GIFT".equals(i.goods().itemKind())).findFirst().orElseThrow();
        var check = new Check(3, purchase.itemId(), 1, Quality.QUALIFIED, null, List.of());
        var posted = commands.check(local, order, second, "sale-first", check);
        assertThat(commands.check(local, order, second, "sale-first", check)).isEqualTo(posted);
        assertThat(jdbc.queryForObject("SELECT status FROM finance_return_posting WHERE aftersale_no=?",
                String.class, second)).isEqualTo("POSTED");
        assertThat(jdbc.queryForObject("SELECT refund_amount FROM finance_refund_txn WHERE aftersale_no=?",
                BigDecimal.class, second)).isEqualByComparingTo("160");
        var nextAttempt = salesReturns.settle(order, second).attempt();
        var paid = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", java.time.LocalDateTime.class)
                .toInstant(java.time.ZoneOffset.UTC);
        salesReturns.confirm(nextAttempt, "WX-REST", paid);
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM trade_order WHERE order_no=?", BigDecimal.class, order))
                .isEqualByComparingTo("240");
        var lateGift = new Check(4, remainingGift.itemId(), 1, Quality.QUALIFIED, null, List.of());
        var accepted = commands.check(local, order, second, "gift-last", lateGift);
        assertThat(commands.check(local, order, second, "gift-last", lateGift)).isEqualTo(accepted);
        commands.close(sales, order, second, "closed-rest",
                new com.rigour.mall.usecase.aftersale.AfterSaleForms.Closure(5, "结案"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn WHERE order_no=?",
                Long.class, order)).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM finance_return_line WHERE order_no=?",
                BigDecimal.class, order)).isEqualByComparingTo("240");
        assertThat(jdbc.queryForObject("SELECT SUM(delta_available) FROM supply_inventory_ledger WHERE biz_type='AFTERSALE_IN' AND biz_no=?",
                Long.class, second)).isEqualTo(2L);
    }

    private void runDue() {
        jdbc.update("UPDATE finance_return_posting SET next_at=UTC_TIMESTAMP(6) WHERE status='WAITING'");
        var due = accounts.duePostings();
        assertThat(due).hasSize(1);
        if (due.getFirst().retries() == 0) {
            verifyManualReview(due.getFirst());
        }
        recovery.run();
    }

    /** 用真实待办的版本触发转人工分支，再回滚该分支以继续原有故障恢复流程。 */
    private void verifyManualReview(OrderReturns.Posting task) {
        String no = task.afterSaleNo();
        var access = AfterSaleAccess.admin(new Actor(staff.access("developer"), "127.0.0.1"), null);
        assertThat(buyer.progress(45101, order).getFirst().settlementStatus()).isEqualTo("NOT_POSTED");
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            assertThat(accounts.resolve(task, "REVIEW")).isOne();
            assertThat(accounts.resolve(task, "WAITING")).isZero();
            assertThat(accounts.reviewPostings(order, List.of(no, "SH777"))).containsExactly(no);
            assertThat(accounts.reviewPostings(order, List.of())).isEmpty();
            assertThat(accounts.reviewPostings(order, List.of("SH777"))).isEmpty();
            assertThat(accounts.reviewPostings("DD777", List.of(no))).isEmpty();
            assertThat(buyer.progress(45101, order)).containsExactly(
                    new BuyerReturns.Progress(no, "INSPECTING", "REVIEW", null, null, null));
            var detail = queries.detail(access, order, no);
            assertThat(detail.settlement().message()).contains("已转财务核实");
            assertThat(detail.settlement().status()).isEqualTo("NOT_POSTED");
            assertThat(detail.settlement().amount()).isNull();
            assertThat(detail.settlement().refundNo()).isNull();
            assertThat(detail.allowedActions()).contains("SETTLE").doesNotContain("CLOSE");
            assertThatThrownBy(() -> buyer.progress(45102, order)).isInstanceOf(BizException.class);
            tx.setRollbackOnly();
        });
        assertThat(buyer.progress(45101, order).getFirst().settlementStatus()).isEqualTo("NOT_POSTED");
    }
}
