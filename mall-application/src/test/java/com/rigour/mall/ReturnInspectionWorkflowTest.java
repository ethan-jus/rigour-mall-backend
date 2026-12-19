package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.aftersale.api.AfterSaleCases.Event;
import com.rigour.mall.aftersale.api.AfterSaleCases.Head;
import com.rigour.mall.aftersale.api.AfterSaleCases.Item;
import com.rigour.mall.catalog.api.dto.Listing;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.catalog.ListingOperations;
import com.rigour.mall.usecase.finance.ledger.CashPaymentSettlement;
import com.rigour.mall.usecase.finance.returns.SalesReturns;
import com.rigour.mall.usecase.finance.returns.SalesReturns.Instruction;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/** 仓库验收、公共售后和会员回执仅在测试内模拟。清算、额度、订单进度与销量读取实际数据库。 */
class ReturnInspectionWorkflowTest extends AdminHttpTestSupport {
    @Autowired SalesReturns settlement;
    @Autowired TradeOrderReads orders;
    @Autowired CashPaymentSettlement payment;
    @Autowired ListingOperations listing;
    @Autowired OrderReturns journal;
    @Autowired TransactionTemplate tx;
    @MockitoBean AfterSaleCases cases;

    private static final String CLUB = "CLUB71201";
    private static final String BUYER = "BUYER71201";
    private static final String CASH = "DD71201";
    private static final String CREDIT = "DD71202";

    @Test
    void checkedCashReturnUsesOriginalClubAndSuccessfulAmountsEvenAfterCallbackLoss() throws Exception {
        cashOrder();
        // 代理人、现任负责人不能替换原下单人。错货或主体不符时不可建立资金单据。
        inspected(CASH, 71501, 1, "CHECK-B", CLUB, BUYER);
        assertThatThrownBy(() -> onInspection(CASH, "SH71501"))
                .isInstanceOf(BizException.class).hasMessageContaining("规格");
        inspected(CASH, 71501, 1, "CHECK-A", "CLUB71288", BUYER);
        assertThatThrownBy(() -> onInspection(CASH, "SH71501"))
                .isInstanceOf(BizException.class).hasMessageContaining("主体");
        inspected(CASH, 71501, 1, "CHECK-A", CLUB, "NEW-MANAGER");
        assertThatThrownBy(() -> onInspection(CASH, "SH71501"))
                .isInstanceOf(BizException.class).hasMessageContaining("主体");
        assertThat(journal.entries(CASH)).isEmpty();
        assertThat(journal.parts(CASH)).isEmpty();

        inspected(CASH, 71501, 1, "CHECK-A", CLUB, BUYER);
        var first = duplicateInspections(CASH, "SH71501");
        assertThat(first.amount()).isEqualByComparingTo("33.33");
        assertThat(first.paymentNo()).isEqualTo("ZF71401");
        assertThat(journal.entries(CASH)).hasSize(1);
        settlement.processing(first.attempt(), now());
        assertThat(onInspection(CASH, "SH71501").status()).isEqualTo("PROCESSING");
        assertCash("PENDING", "33.33", "0", 3);
        assertThat(closed).isEmpty();
        var failed = now();
        settlement.fail(first.attempt(), "DECLINED", failed);
        settlement.fail(first.attempt(), "DECLINED", failed);
        assertThat(onInspection(CASH, "SH71501").status()).isEqualTo("FAILED");
        assertCash("FAILED", "0", "0", 3);
        assertThat(closed).isEmpty();
        assertThat(reversals).isEmpty();

        var retry = settlement.retry(first.attempt());
        assertThat(settlement.retry(first.attempt())).isEqualTo(retry);
        assertThat(retry.refundNo()).isEqualTo(first.refundNo());
        assertThat(retry.attemptNo()).isEqualTo(2);
        assertThatThrownBy(() -> settlement.confirm(first.attempt(), "WX-STALE", now()))
                .isInstanceOf(BizException.class);
        var success = now();
        tx.executeWithoutResult(status -> {
            settlement.confirm(retry.attempt(), "WX-71501", success);
            status.setRollbackOnly();
        });
        assertCash("PENDING", "33.33", "0", 3);
        assertThat(closed).isEmpty();

        // 原路出款已成功，模拟会员侧已处理但回执丢失。重放只补结案，不能重建退款或重复冲销。
        loseAcknowledgment = true;
        assertThatThrownBy(() -> onSuccess(retry, "WX-71501", success)).isInstanceOf(TimeoutException.class);
        assertCash("PARTIAL", "0", "33.33", 2);
        assertThat(closed).isEmpty();
        assertThat(reversals).containsOnlyKeys("SH71501");
        onSuccess(retry, "WX-71501", success);
        onSuccess(retry, "WX-71501", success);
        assertThat(closed).containsExactly("SH71501");
        assertThat(cases.heads(CASH).getFirst().status()).isEqualTo("COMPLETED");
        assertThat(reversals.get("SH71501")).isEqualTo(new Reversal(CASH, CLUB, BUYER, new BigDecimal("33.33"), 3));

        inspected(CASH, 71502, 1, "CHECK-A", CLUB, BUYER);
        // 同一验收事件处理两个不同配送批次的申请行，按原实购行累计退两件。
        var line = cases.items(List.of(CASH)).getFirst();
        var other = new Item(71506, line.no(), CASH, "SHIP71506", line.kind(), line.sourceId(),
                line.skuCode(), 71506L, 1, 1, 1, "DONE", line.status(), line.type(), line.source(),
                line.reason(), line.createdAt(), null);
        var batch = cases.events(line.no()).getFirst();
        var second = new Event(batch.id(), batch.no(), batch.stage(), null, null, null, null, null,
                other.id(), 1, "QUALIFIED", batch.time());
        when(cases.items(List.of(CASH))).thenReturn(List.of(line, other));
        when(cases.events(line.no())).thenReturn(List.of(batch, second));
        var rest = onInspection(CASH, "SH71502");
        assertThat(rest.refundNo()).isNotEqualTo(first.refundNo());
        assertThat(rest.amount()).isEqualByComparingTo("66.67");
        var last = now();
        onSuccess(rest, "WX-71502", last);
        onSuccess(rest, "WX-71502", last);
        assertCash("REFUNDED", "0", "100", 0);
        assertThat(journal.parts(CASH)).hasSize(2);
        assertThat(journal.entries(CASH)).hasSize(2);
        assertThat(reversals.get("SH71502")).isEqualTo(new Reversal(CASH, CLUB, BUYER, new BigDecimal("66.67"), 9));
        assertThat(reversals.values().stream().mapToInt(Reversal::points).sum()).isEqualTo(12);
        assertThat(reversals.values().stream().map(Reversal::amount).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("100");
        assertThat(closed).containsExactlyInAnyOrder("SH71501", "SH71502");
    }

    @Test
    void unpaidReturnClosesAfterCommitAndOnlyReleasesOriginalCredit() throws Exception {
        creditOrder();
        inspected(CREDIT, 71503, 1, "CHECK-B", CLUB, BUYER);
        when(cases.events("SH71503")).thenReturn(List.of());
        assertThatThrownBy(() -> onInspection(CREDIT, "SH71503")).isInstanceOf(BizException.class);
        inspected(CREDIT, 71503, 1, "CHECK-B", CLUB, BUYER);
        var correct = cases.events("SH71503").getFirst();
        var orphan = new Event(71508, "SH71503", "WAREHOUSE_CHECK", null, null, null, null, null,
                71998L, 1, "QUALIFIED", now());
        when(cases.events("SH71503")).thenReturn(List.of(correct, orphan));
        assertThatThrownBy(() -> onInspection(CREDIT, "SH71503"))
                .isInstanceOf(BizException.class).hasMessageContaining("未匹配");
        when(cases.events("SH71503")).thenReturn(List.of(correct));
        tx.executeWithoutResult(status -> {
            assertThat(settlement.settle(CREDIT, "SH71503").amount()).isEqualByComparingTo("33.33");
            status.setRollbackOnly();
        });
        assertCredit("OPEN", "0", "100", 3, 0);
        assertThat(closed).isEmpty();
        var first = duplicateInspections(CREDIT, "SH71503");
        assertThat(first.refundNo()).isNull();
        assertThat(first.amount()).isEqualByComparingTo("33.33");
        assertCredit("OPEN", "33.33", "66.67", 2, 1);
        assertThat(closed).containsExactly("SH71503");

        inspected(CREDIT, 71504, 2, "CHECK-B", CLUB, BUYER);
        // 一行两件分两次验收。第一批到达时不可按整行释放额度，补齐后一次入账。
        var batch = new Event(71509, "SH71504", "WAREHOUSE_CHECK", null, null, null, null, null,
                71504L, 1, "QUALIFIED", now());
        when(cases.events("SH71504")).thenReturn(List.of(batch));
        assertThatThrownBy(() -> onInspection(CREDIT, "SH71504"))
                .isInstanceOf(BizException.class).hasMessageContaining("验收");
        assertCredit("OPEN", "33.33", "66.67", 2, 1);
        when(cases.events("SH71504")).thenReturn(List.of(batch, batch));
        assertThatThrownBy(() -> onInspection(CREDIT, "SH71504"))
                .isInstanceOf(BizException.class).hasMessageContaining("重复");
        assertCredit("OPEN", "33.33", "66.67", 2, 1);
        var batch2 = new Event(71510, "SH71504", "WAREHOUSE_CHECK", null, null, null, null, null,
                71504L, 1, "QUALIFIED", now());
        when(cases.events("SH71504")).thenReturn(List.of(batch, batch2));
        var last = duplicateInspections(CREDIT, "SH71504");
        assertThat(last.refundNo()).isNull();
        assertThat(last.amount()).isEqualByComparingTo("66.67");
        assertCredit("CLOSED", "100", "0", 0, 2);
        assertThat(closed).containsExactlyInAnyOrder("SH71503", "SH71504");
        // 此样本未收款，会员侧无原积分和采购入账，不能产生负积分。
        assertThat(reversals).isEmpty();
    }

    private void assertCash(String status, String pending, String refunded, long net) {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order o JOIN finance_receivable r ON o.order_no=r.order_no
                WHERE o.order_no=? AND o.status='COMPLETED' AND o.payable_amount=100 AND r.received_amount=100
                  AND o.refund_status=? AND o.refunding_amount=? AND o.refunded_amount=?
                """, Integer.class, CASH, status, pending, refunded)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COALESCE(SUM(refund_amount),0) FROM finance_refund_txn
                WHERE order_no=? AND payment_txn_no='ZF71401' AND status='SUCCEEDED'
                """, BigDecimal.class, CASH)).isEqualByComparingTo(refunded);
        assertSales("CHECK-A", net);
    }

    private void assertCredit(String status, String reduction, String used, long net, int count) {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM finance_receivable r JOIN credit_reservation h ON r.order_no=h.order_no
                JOIN credit_account a ON h.account_id=a.id AND r.club_code=a.club_code
                WHERE r.order_no=? AND r.club_code=? AND r.receivable_amount=100 AND r.received_amount=0
                  AND r.status=? AND r.adjusted_amount=? AND h.released_amount=? AND a.used_amount=?
                """, Integer.class, CREDIT, CLUB, status, reduction, reduction, used)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM credit_movement WHERE order_no=? AND biz_type='RETURN_RELEASE'
                """, Integer.class, CREDIT)).isEqualTo(count);
        assertThat(journal.entries(CREDIT)).hasSize(count);
        assertThat(journal.parts(CREDIT)).hasSize(count);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn WHERE order_no=?",
                Integer.class, CREDIT)).isZero();
        assertSales("CHECK-B", net);
    }

    private void assertSales(String sku, long net) {
        var product = mock(Listing.class);
        when(product.skuCode()).thenReturn(sku);
        var metrics = listing.metrics(List.of(product)).get(sku);
        assertThat(metrics.totalSalesQuantity()).isEqualTo(3);
        assertThat(metrics.netSalesQuantity()).isEqualTo(net);
    }

    private Instruction duplicateInspections(String order, String sale) throws Exception {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var initial = pool.submit(() -> onInspection(order, sale));
            var repeat = pool.submit(() -> onInspection(order, sale));
            var result = initial.get(10, TimeUnit.SECONDS);
            assertThat(repeat.get(10, TimeUnit.SECONDS)).isEqualTo(result);
            return result;
        }
    }

    private record Reversal(String order, String club, String buyer, BigDecimal amount, int points) {}

    private final Map<String, Reversal> reversals = new ConcurrentHashMap<>();
    private final Set<String> closed = ConcurrentHashMap.newKeySet();
    private boolean loseAcknowledgment;

    /** 代替公共售后通知与会员回执。仅从已经提交的订单和财务状态取数，不按现任负责人转移归属。 */
    private Instruction onInspection(String orderNo, String sale) throws TimeoutException {
        var task = settlement.settle(orderNo, sale);
        if ("COMPLETED".equals(task.status())) {
            var order = orders.find(task.orderNo());
            // 模拟会员原入账明细按两次退货分配 3、9 积分，不引入生产换算规则。
            var points = Map.of("SH71501", 3, "SH71502", 9).get(task.afterSaleNo());
            if (points != null) {
                var reversal = new Reversal(task.orderNo(), order.clubCode(), order.userNo(), task.amount(), points);
                var prior = reversals.putIfAbsent(task.afterSaleNo(), reversal);
                if (prior != null) {
                    assertThat(prior).isEqualTo(reversal);
                }
                if (loseAcknowledgment) {
                    loseAcknowledgment = false;
                    throw new TimeoutException("模拟会员回执丢失");
                }
            }
            closed.add(task.afterSaleNo());
        }
        return task;
    }

    private void onSuccess(Instruction task, String serial, Instant time) throws TimeoutException {
        settlement.confirm(task.attempt(), serial, time);
        onInspection(task.orderNo(), task.afterSaleNo());
    }

    private void inspected(String no, long id, int quantity, String sku, String club, String user) {
        var time = now();
        String sale = "SH" + id;
        // 现金样本由后台销售代办，会员本人提交账期样本，两条路径均沿用原订单归属。
        boolean agent = CASH.equals(no);
        long source = agent ? 71301 : 71302;
        var head = new Head(id, sale, no, user, "RETURN_REFUND", agent ? "ADMIN" : "MINI", "INSPECTING",
                "退货", null, 4, time, agent ? 71999L : null, club);
        var item = new Item(id, sale, no, "SHIP" + source, "SALE", source, sku, source, quantity,
                quantity, quantity, "DONE", head.status(), head.type(), head.source(), head.reason(), time, null);
        var check = new Event(id, sale, "WAREHOUSE_CHECK", null, null, null, null, null, item.id(),
                quantity, "QUALIFIED", time);
        var completed = new Head(id, sale, no, user, head.type(), head.source(), "COMPLETED",
                head.reason(), null, 5, time, head.creator(), club);
        when(cases.heads(no)).thenAnswer(call -> List.of(closed.contains(sale) ? completed : head));
        when(cases.items(List.of(no))).thenReturn(List.of(item));
        when(cases.events(sale)).thenReturn(List.of(check));
    }

    private Instant now() {
        return jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class).toInstant(ZoneOffset.UTC);
    }

    private void cashOrder() {
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,
                    discount_amount,payable_amount,status,created_at,paid_at,completed_at,current_price_version_no,freight_amount)
                VALUES (71201,'DD71201','CLUB','CASH','BUYER71201','CLUB71201',125,25,100,'COMPLETED',
                    UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE,UTC_TIMESTAMP(6)-INTERVAL 10 SECOND,
                    UTC_TIMESTAMP(6)-INTERVAL 1 SECOND,1,0)
                """);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (71201,'DD71201',1,'SYSTEM_QUOTE',125,0.8,100)
                """);
        jdbc.update("""
                INSERT INTO trade_order_item(id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,sku_spec_snapshot,
                    ordered_qty,shipped_qty,accepted_qty,unit_price,sale_quantity,sale_unit,sale_unit_price,
                    line_discount_amount,line_payable_amount)
                VALUES (71301,'DD71201','ZS71301','CHECK-GOODS','CHECK-A','退货验证','三件装',3,3,3,41.66,1,'CASE',125,25,100)
                """);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount)
                VALUES (71401,'AR71401','DD71201','CLUB71201',100)
                """);
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                SELECT 71401,'ZF71401',order_no,'WECHAT','WX71401',100,'SUCCEEDED',paid_at,current_price_version_no
                FROM trade_order WHERE order_no='DD71201'
                """);
        assertThat(payment.settle(CASH, "WX71401")).isTrue();
    }

    private void creditOrder() {
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,
                    discount_amount,payable_amount,status,credit_term_code,credit_term_days,created_at,completed_at,
                    current_price_version_no,freight_amount)
                VALUES (71202,'DD71202','CLUB','CREDIT','BUYER71201','CLUB71201',100,0,100,'COMPLETED','NET15',15,
                    UTC_TIMESTAMP()-INTERVAL 1 DAY,UTC_TIMESTAMP(),1,0)
                """);
        jdbc.update("""
                INSERT INTO contract_order_agreement(id,contract_no,order_no,club_code,template_code,template_version_no,
                    contract_amount,credit_days,due_date,status,signed_at,signer_user_no,sign_mode,signature_image,signed_pdf)
                SELECT 71202,'HT71202',o.order_no,o.club_code,'CT-15',1,o.payable_amount,o.credit_term_days,
                    DATE(o.created_at + INTERVAL 8 HOUR) + INTERVAL 15 DAY,'SIGNED',o.created_at - INTERVAL 1 SECOND,
                    o.user_no,'HANDWRITING',JSON_OBJECT('file_key','test/HT71202.png','url',''),
                    JSON_OBJECT('file_key','test/HT71202.pdf','url','')
                FROM trade_order o WHERE o.id=71202
                """);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (71202,'DD71202',1,'SYSTEM_QUOTE',100,1,100)
                """);
        jdbc.update("""
                INSERT INTO trade_order_item(id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,sku_spec_snapshot,
                    ordered_qty,shipped_qty,accepted_qty,unit_price,sale_quantity,sale_unit,sale_unit_price,
                    line_discount_amount,line_payable_amount)
                VALUES (71302,'DD71202','ZS71302','CHECK-GOODS','CHECK-B','退货验证','三件装',3,3,3,33.33,1,'CASE',100,0,100)
                """);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,due_date)
                SELECT 71402,'AR71402',order_no,club_code,contract_amount,due_date
                FROM contract_order_agreement WHERE id=71202
                """);
        jdbc.update("INSERT INTO credit_account(id,club_code,credit_limit,used_amount) VALUES(71402,'CLUB71201',500,100)");
        jdbc.update("INSERT INTO credit_reservation(id,order_no,account_id,reserved_amount) VALUES(71402,'DD71202',71402,100)");
        jdbc.update("""
                INSERT INTO credit_movement(id,account_id,order_no,biz_type,biz_no,delta_amount,after_used_amount)
                VALUES (71402,71402,'DD71202','RESERVE','DD71202',100,100)
                """);
    }
}
