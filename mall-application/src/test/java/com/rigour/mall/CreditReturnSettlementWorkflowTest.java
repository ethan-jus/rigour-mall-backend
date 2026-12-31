package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleCommands;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Apply;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Check;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Closure;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Quality;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Return;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.ReturnMode;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Review;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Selection;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Type;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
import com.rigour.mall.usecase.finance.ledger.LedgerQueries;
import com.rigour.mall.usecase.finance.returns.BuyerReturns;
import com.rigour.mall.usecase.finance.returns.SalesReturns;
import com.rigour.mall.usecase.trade.ManageOrderQueries;
import com.rigour.mall.usecase.trade.MiniMemberOrders;
import com.rigour.mall.usecase.trade.OrderListCriteria;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** 隔离 MySQL 验证已签账期订单的分次退货，贯通会员申请、仓库验收、应收调整和额度释放。 */
class CreditReturnSettlementWorkflowTest extends AdminHttpTestSupport {
    private static final long BUYER = 68101;
    private static final String ORDER = "DD68201";
    private static final long RECEIPT_LINE = 68401;

    @Autowired BuyerReturns buyer;
    @Autowired MiniMemberOrders memberOrders;
    @Autowired ManageOrderQueries adminOrders;
    @Autowired LedgerQueries accounts;
    @Autowired SqlSession sql;
    @Autowired SalesReturns settlement;
    @Autowired StaffPlatform staff;
    @Autowired AfterSaleCommands commands;
    @Autowired AfterSaleQueries queries;
    @Autowired TransactionTemplate transactions;

    @Test
    void reducesOnlyUnpaidDebtAndReleasesExactlyOncePerInspectedReturn() throws Exception {
        var admin = new Browser();
        admin.login("developer", BOOTSTRAP, 200);
        long warehouse = warehouse(admin, "账期退货验收仓").get("id").asLong();
        seed(warehouse);
        var firstItem = List.of(new Selection(RECEIPT_LINE, 1));
        var quote = buyer.estimate(BUYER, ORDER, firstItem);
        assertThat(quote.refundAmount()).isZero();
        assertThat(quote.adjustmentAmount()).isEqualByComparingTo("33.33");
        assertThat(buyer.estimate(BUYER, ORDER, List.of(new Selection(RECEIPT_LINE, 3))).adjustmentAmount())
                .isEqualByComparingTo("100");
        checkCreditReceipt(firstItem);
        var first = inspect(warehouse, firstItem, "first");
        assertBalance("0", "100", "OPEN", 0);

        // 模拟历史部分收款，试算与最终入账均需拦截，不得混合自动退款与释放额度。
        jdbc.update("UPDATE finance_receivable SET received_amount=20,status='PARTIAL_PAID' WHERE order_no=?", ORDER);
        assertThatThrownBy(() -> buyer.estimate(BUYER, ORDER, firstItem)).isInstanceOf(BizException.class);
        var bypass = new Apply(Type.RETURN_REFUND, "退货", null, firstItem, List.of());
        assertThatThrownBy(() -> buyer.apply(BUYER, ORDER, "partial", bypass)).isInstanceOf(BizException.class);
        assertThat(buyer.progress(BUYER, ORDER)).hasSize(1);
        assertThatThrownBy(() -> settlement.settle(ORDER, first)).isInstanceOf(BizException.class);
        assertBalance("0", "100", "PARTIAL_PAID", 0);
        jdbc.update("UPDATE finance_receivable SET received_amount=0,status='OPEN' WHERE order_no=?", ORDER);

        // 旧账即使被误标为未收款，只要有有效核销分摊就不能释放授信。
        transactions.executeWithoutResult(tx -> {
            jdbc.update("""
                    INSERT INTO finance_receipt(id,receipt_no,club_code,pay_channel,bank_serial_no,amount,
                        unallocated_amount,status,received_at)
                    VALUES (68503,'SK68503','CLUB68601','BANK_TRANSFER','00068503',20,0,'CONFIRMED',UTC_TIMESTAMP(6)-INTERVAL 20 SECOND)
                    """);
            jdbc.update("""
                    INSERT INTO finance_receipt_allocation(id,receipt_no,receivable_no,allocated_amount,alloc_type)
                    VALUES (68504,'SK68503','AR68501',20,'ALLOCATE')
                    """);
            assertThatThrownBy(() -> settlement.settle(ORDER, first)).isInstanceOf(BizException.class);
            // 归属异常也不能放开重复收款和退货冲减。
            jdbc.update("UPDATE finance_receipt SET club_code='OTHER' WHERE id=68503");
            sql.clearCache();
            var actor = new Actor(staff.access("developer"), "127.0.0.1");
            var open = accounts.receivable(actor, "AR68501").account();
            assertThat(open.confirmedAt()).isNull();
            assertThat(open.canConfirm()).isFalse();
            assertThat(open.confirmBlockReason()).contains("已有收款记录");
            assertThatThrownBy(() -> settlement.settle(ORDER, first)).isInstanceOf(BizException.class);
            assertBalance("0", "100", "OPEN", 0);
            tx.setRollbackOnly();
        });

        // 支付进行中、待核对或已到账未核销时，禁止把这笔款当成纯未收账款处理。
        for (String status : List.of("PENDING", "RECONCILE_NEEDED", "SUCCEEDED")) {
            transactions.executeWithoutResult(tx -> {
                jdbc.update("""
                        INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                        VALUES (68502,'ZF68502','DD68201','WECHAT','WX68502',100,?,
                            IF(?='SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 30 SECOND,NULL),1)
                        """, status, status);
                assertThatThrownBy(() -> settlement.settle(ORDER, first)).as(status).isInstanceOf(BizException.class);
                assertBalance("0", "100", "OPEN", 0);
                tx.setRollbackOnly();
            });
        }

        // 仅明确按应收结算的签署快照允许无预占冲减。历史单不得以缺失预占作为豁免依据。
        transactions.executeWithoutResult(tx -> {
            jdbc.update("DELETE FROM credit_movement WHERE order_no=?", ORDER);
            jdbc.update("DELETE FROM credit_reservation WHERE order_no=?", ORDER);
            assertThatThrownBy(() -> buyer.estimate(BUYER, ORDER, firstItem)).isInstanceOf(BizException.class);
            tx.setRollbackOnly();
        });
        transactions.executeWithoutResult(tx -> {
            jdbc.update("DELETE FROM credit_movement WHERE order_no=?", ORDER);
            jdbc.update("DELETE FROM credit_reservation WHERE order_no=?", ORDER);
            jdbc.update("UPDATE contract_order_agreement SET signed_snapshot=JSON_OBJECT('settlement_basis',"
                    + "'RECEIVABLE_ONLY') WHERE order_no=?", ORDER);
            var adjusted = settlement.settle(ORDER, first);
            var viewer = AfterSaleAccess.admin(new Actor(staff.access("developer"), "127.0.0.1"), null);
            var result = queries.detail(viewer, ORDER, first).settlement();
            assertThat(result.status()).isEqualTo("ADJUSTED");
            assertThat(result.message()).isEqualTo("应收已冲减");
            assertThat(result.amount()).isEqualByComparingTo("33.33");
            assertThat(adjusted.amount()).isEqualByComparingTo("33.33");
            assertThat(settlement.settle(ORDER, first)).isEqualTo(adjusted);
            assertThat(jdbc.queryForObject("SELECT adjusted_amount FROM finance_receivable WHERE order_no=?",
                    BigDecimal.class, ORDER)).isEqualByComparingTo("33.33");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_movement WHERE order_no=?",
                    Integer.class, ORDER)).isZero();
            assertThat(jdbc.queryForObject("SELECT used_amount FROM credit_account WHERE id=68601",
                    BigDecimal.class)).isEqualByComparingTo("100");
            tx.setRollbackOnly();
        });

        // 外层事务回滚时，分摊、调整、占额和流水应全部恢复。
        transactions.executeWithoutResult(tx -> {
            assertThat(settlement.settle(ORDER, first).amount()).isEqualByComparingTo("33.33");
            assertBalance("33.33", "66.67", "OPEN", 1);
            tx.setRollbackOnly();
        });
        assertBalance("0", "100", "OPEN", 0);

        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var initial = pool.submit(() -> settlement.settle(ORDER, first));
            var retry = pool.submit(() -> settlement.settle(ORDER, first));
            var task = initial.get(15, TimeUnit.SECONDS);
            assertThat(retry.get(15, TimeUnit.SECONDS)).isEqualTo(task);
            assertThat(task.status()).isEqualTo("COMPLETED");
            assertThat(task.refundNo()).isNull();
            assertThat(task.paymentNo()).isNull();
            assertThat(task.amount()).isEqualByComparingTo("33.33");
        }
        assertBalance("33.33", "66.67", "OPEN", 1);
        var reader = new Actor(staff.access("developer"), "127.0.0.1");
        assertThat(adminOrders.detail(reader, ORDER, null).items().getFirst().returnedQty()).isEqualTo(1);
        assertNetRefundAfterReduction();
        var rest = List.of(new Selection(RECEIPT_LINE, 2));
        assertThat(buyer.estimate(BUYER, ORDER, rest).adjustmentAmount()).isEqualByComparingTo("66.67");
        var second = inspect(warehouse, rest, "last");
        assertBalance("100", "0", "CLOSED", 2);
        var sales = AfterSaleAccess.admin(new Actor(staff.access("developer"), "127.0.0.1"), null);
        var posted = queries.detail(sales, ORDER, second).settlement();
        assertThat(posted.status()).isEqualTo("ADJUSTED");
        assertThat(posted.message()).isEqualTo("应收已冲减");
        assertThat(posted.amount()).isEqualByComparingTo("66.67");
        assertThat(settlement.settle(ORDER, second).amount()).isEqualByComparingTo("66.67");
        assertThat(settlement.settle(ORDER, first).amount()).isEqualByComparingTo("33.33");
        assertBalance("100", "0", "CLOSED", 2);
        var adjusted = adminOrders.detail(new Actor(staff.access("developer"), "127.0.0.1"), ORDER, null).payment();
        assertThat(adminOrders.detail(reader, ORDER, null).items().getFirst().returnedQty()).isEqualTo(3);
        assertThat(adminOrders.detail(reader, ORDER, null).receivable().adjustedAmount()).isEqualByComparingTo("100");
        assertThat(adjusted.refundedAmount()).isZero();
        assertThat(adjusted.refundingAmount()).isZero();
        assertThat(adjusted.refunds()).isEmpty();
        var detail = memberOrders.detail(BUYER, ORDER);
        assertThat(detail.order().paymentStatus()).isEqualTo(OrderPaymentStatus.CANCELED);
        assertThat(detail.order().closed()).isFalse();
        assertThat(detail.order().closedAt()).isNull();
        assertThat(detail.order().closeReason()).isNull();
        assertThat(detail.order().outstandingAmount()).isZero();
        assertThat(detail.order().settledAt()).isNull();
        assertThat(detail.order().reminderDue()).isFalse();
        assertThat(detail.financeConfirmed()).isFalse();
        assertThat(detail.canApplyInvoice()).isFalse();
        for (var status : OrderPaymentStatus.values()) {
            var page = memberOrders.page(BUYER, false, null, ORDER, OrderSettlementMode.CREDIT, status, null, 1, 10);
            assertThat(page.total()).isEqualTo(status == OrderPaymentStatus.CANCELED ? 1 : 0);
        }
        assertThat(buyer.progress(BUYER, ORDER)).hasSize(2).allSatisfy(row -> {
            assertThat(row.settlementStatus()).isEqualTo("COMPLETED");
            assertThat(row.refundAmount()).isZero();
            assertThat(row.refundNo()).isNull();
        });
        // 即使累计释放数对平，本张退货对应的占额释放凭据也必须存在且金额一致。
        transactions.executeWithoutResult(tx -> {
            assertThat(jdbc.update("""
                    UPDATE credit_movement SET deleted=1 WHERE biz_type='RETURN_RELEASE' AND biz_no=?
                    """, first)).isOne();
            assertThatThrownBy(() -> commands.close(sales, ORDER, first, "missing-release", new Closure(4, "")))
                    .isInstanceOf(BizException.class).hasMessageContaining("退货流水");
            assertThat(queries.detail(sales, ORDER, first).status()).isEqualTo("INSPECTING");
            tx.setRollbackOnly();
        });
        transactions.executeWithoutResult(tx -> {
            assertThat(jdbc.update("""
                    UPDATE credit_movement SET delta_amount=-33.32 WHERE biz_type='RETURN_RELEASE' AND biz_no=?
                    """, first)).isOne();
            assertThatThrownBy(() -> commands.close(sales, ORDER, first, "bad-release", new Closure(4, "")))
                    .isInstanceOf(BizException.class).hasMessageContaining("退货流水");
            tx.setRollbackOnly();
        });
        for (var no : List.of(first, second)) {
            assertThat(queries.detail(sales, ORDER, no).allowedActions()).contains("CLOSE");
            commands.close(sales, ORDER, no, "close-" + no, new Closure(4, "核实冲减"));
            assertThat(queries.detail(sales, ORDER, no).status()).isEqualTo("COMPLETED");
        }
        assertBalance("100", "0", "CLOSED", 2);
    }

    private void checkCreditReceipt(List<Selection> items) {
        var actor = new Actor(staff.access("developer"), "127.0.0.1");
        var filter = new OrderListCriteria(ORDER, null, null, null, null, null, null, false, 1, 10);
        transactions.executeWithoutResult(tx -> {
            jdbc.update("UPDATE finance_receivable SET received_amount=100,status='PAID' WHERE order_no=?", ORDER);
            jdbc.update("UPDATE credit_reservation SET released_amount=100,status='RELEASED' WHERE order_no=?", ORDER);
            jdbc.update("UPDATE credit_account SET used_amount=0 WHERE id=68601");
            jdbc.update("""
                    INSERT INTO finance_receipt(id,receipt_no,club_code,pay_channel,bank_serial_no,amount,
                        unallocated_amount,status,received_at)
                    VALUES (68503,'SK68503','CLUB68601','WECHAT','WX68502',100,0,'CONFIRMED',UTC_TIMESTAMP(6)-INTERVAL 20 SECOND)
                    """);
            jdbc.update("""
                    INSERT INTO finance_receipt_allocation(id,receipt_no,receivable_no,allocated_amount,alloc_type)
                    VALUES (68504,'SK68503','AR68501',100,'ALLOCATE')
                    """);
            assertThatThrownBy(() -> buyer.estimate(BUYER, ORDER, items))
                    .isInstanceOf(BizException.class).hasMessageContaining("账期收款流水");
            var warning = adminOrders.detail(actor, ORDER, null).order().paymentWarning();
            assertThat(warning).contains("缺少可核验的微信支付流水");
            assertThat(adminOrders.list(actor, filter).items().getFirst().paymentWarning()).isEqualTo(warning);
            assertThat(accounts.receivable(actor, "AR68501").account().receiptWarning()).contains("账期微信到账");
            // 线下收款没有微信流水，仍能试算并交财务处理。
            jdbc.update("UPDATE finance_receipt SET pay_channel='BANK_TRANSFER' WHERE id=68503");
            sql.clearCache();
            assertThat(adminOrders.detail(actor, ORDER, null).order().paymentWarning()).isNull();
            assertThat(accounts.receivable(actor, "AR68501").account().receiptWarning()).isNull();
            assertThat(buyer.estimate(BUYER, ORDER, items).refundAmount()).isEqualByComparingTo("33.33");
            jdbc.update("UPDATE finance_receipt SET pay_channel='WECHAT' WHERE id=68503");
            jdbc.update("""
                    INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                    VALUES (68502,'ZF68502','DD68201','WECHAT','WX68502',100,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 30 SECOND,2)
                    """);
            sql.clearCache();
            assertThatThrownBy(() -> buyer.estimate(BUYER, ORDER, items))
                    .isInstanceOf(BizException.class).hasMessageContaining("账期收款流水");
            assertThat(adminOrders.detail(actor, ORDER, null).order().paymentWarning()).contains("支付渠道流水异常");
            assertThat(accounts.receivable(actor, "AR68501").account().receiptWarning()).contains("账期微信到账");
            jdbc.update("UPDATE finance_payment_txn SET price_version_no=1 WHERE id=68502");
            sql.clearCache();
            assertThat(adminOrders.detail(actor, ORDER, null).order().paymentWarning()).isNull();
            var settled = memberOrders.detail(BUYER, ORDER).order().settledAt();
            assertThat(settled).isNotNull().isEqualTo(accounts.receivable(actor, "AR68501").account().confirmedAt());
            assertThat(accounts.receivable(actor, "AR68501").history()).hasSize(1);
            assertThat(buyer.estimate(BUYER, ORDER, items).refundAmount()).isEqualByComparingTo("33.33");
            // 相同订单号和金额不能替代收款主体核验。支付状态仍保留账面值，核销时间不能串用。
            jdbc.update("UPDATE finance_receipt SET club_code='OTHER' WHERE id=68503");
            sql.clearCache();
            var detail = memberOrders.detail(BUYER, ORDER);
            assertThat(detail.order().settledAt()).isNull();
            assertThat(detail.financeConfirmed()).isFalse();
            assertThat(detail.canApplyInvoice()).isFalse();
            var page = memberOrders.page(BUYER, false, null, ORDER,
                    OrderSettlementMode.CREDIT, OrderPaymentStatus.PAID, null, 1, 10);
            assertThat(page.items().getFirst().settledAt()).isNull();
            assertThat(accounts.receivable(actor, "AR68501").account().confirmedAt()).isNull();
            assertThat(accounts.receivable(actor, "AR68501").history()).isEmpty();
            assertThat(adminOrders.detail(actor, ORDER, null).order().paymentWarning()).contains("缺少有效收款记录");
            tx.setRollbackOnly();
        });
    }

    /** 原应收 100，先退一件冲减 33.33，收余款 66.67 后的退款进度只能以实际核销为准。 */
    private void assertNetRefundAfterReduction() {
        var actor = new Actor(staff.access("developer"), "127.0.0.1");
        var filter = new OrderListCriteria(ORDER, null, null, null, null, null, null, false, 1, 10);
        transactions.executeWithoutResult(tx -> {
            jdbc.update("UPDATE finance_receivable SET received_amount=66.67,status='PAID' WHERE order_no=?", ORDER);
            jdbc.update("""
                    INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                    VALUES (68502,'ZF68502','DD68201','WECHAT','WX68502',66.67,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 30 SECOND,1)
                    """);
            jdbc.update("""
                    INSERT INTO finance_receipt(id,receipt_no,club_code,pay_channel,bank_serial_no,amount,
                        unallocated_amount,status,received_at)
                    VALUES (68503,'SK68503','CLUB68601','WECHAT','WX68502',66.67,0,'CONFIRMED',UTC_TIMESTAMP(6)-INTERVAL 20 SECOND)
                    """);
            jdbc.update("""
                    INSERT INTO finance_receipt_allocation(id,receipt_no,receivable_no,allocated_amount,alloc_type)
                    VALUES (68504,'SK68503','AR68501',66.67,'ALLOCATE')
                    """);
            jdbc.update("""
                    INSERT INTO finance_refund_txn(id,refund_no,payment_txn_no,order_no,channel,refund_amount,
                        status,refunded_at,channel_refund_no)
                    VALUES (68505,'TK68505','ZF68502','DD68201','WECHAT',20,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 10 SECOND,'WX-R68505')
                    """);
            var partial = adminOrders.detail(actor, ORDER, null);
            assertThat(partial.order().paymentWarning()).contains("已部分退款");
            assertThat(partial.payment().refundedAmount()).isEqualByComparingTo("20");
            assertThat(partial.receivable().adjustedAmount()).isEqualByComparingTo("33.33");
            assertThat(partial.payment().netReceivedAmount()).isEqualByComparingTo("46.67");
            jdbc.update("UPDATE finance_refund_txn SET refund_amount=66.67 WHERE id=68505");
            // JDBC 模拟外部回执后清除当前事务中 MyBatis 的前一次查询结果。
            sql.clearCache();
            var warning = adminOrders.detail(actor, ORDER, null).order().paymentWarning();
            assertThat(warning).contains("已全额退款").doesNotContain("已部分退款", "支付渠道流水异常");
            assertThat(adminOrders.list(actor, filter).items().getFirst().paymentWarning()).isEqualTo(warning);
            jdbc.update("UPDATE finance_receipt_allocation SET allocated_amount=65 WHERE id=68504");
            sql.clearCache();
            assertThat(adminOrders.detail(actor, ORDER, null).payment().netReceivedAmount()).isNull();
            assertThat(adminOrders.detail(actor, ORDER, null).order().paymentWarning())
                    .contains("缺少有效收款记录").doesNotContain("已全额退款", "已部分退款");
            tx.setRollbackOnly();
        });
    }

    private String inspect(long warehouse, List<Selection> items, String key) {
        var actor = new Actor(staff.access("developer"), "127.0.0.1");
        var sales = AfterSaleAccess.admin(actor, null);
        var form = new Apply(Type.RETURN_REFUND, "退货", null, items, List.of());
        var no = buyer.apply(BUYER, ORDER, "apply-" + key, form).afterSaleNo();
        assertThatThrownBy(() -> settlement.settle(ORDER, no)).isInstanceOf(BizException.class);
        commands.review(sales, ORDER, no, "approve-" + key, new Review(1, true, null));
        commands.register(AfterSaleAccess.buyer(BUYER), ORDER, no, "return-" + key,
                new Return(2, ReturnMode.PICKUP, null, null, "已交接", List.of()));
        var item = queries.detail(sales, ORDER, no).items().getFirst();
        // 首次验收时遇到历史部分付款，自动清算须保留实收并阻止冲减。纠正后再验证重试。
        if ("first".equals(key)) {
            jdbc.update("UPDATE finance_receivable SET received_amount=20,status='PARTIAL_PAID' WHERE order_no=?", ORDER);
        }
        commands.check(AfterSaleAccess.admin(actor, warehouse), ORDER, no, "check-" + key,
                new Check(3, item.itemId(), items.getFirst().quantity(), Quality.QUALIFIED, null, List.of()));
        if ("first".equals(key)) {
            assertThat(queries.detail(sales, ORDER, no).allowedActions()).contains("SETTLE").doesNotContain("CLOSE");
            jdbc.update("UPDATE finance_receivable SET received_amount=0,status='OPEN' WHERE order_no=?", ORDER);
        }
        return no;
    }

    private void assertBalance(String reduced, String used, String status, int count) {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order WHERE order_no=? AND refund_status IS NULL
                    AND refunding_amount IS NULL AND refunded_amount IS NULL
                """, Long.class, ORDER)).as("未付款冲减不属于原路退款").isOne();
        assertThat(jdbc.queryForObject("SELECT status FROM finance_receivable WHERE order_no=?", String.class, ORDER))
                .isEqualTo(status);
        assertThat(jdbc.queryForObject("SELECT adjusted_amount FROM finance_receivable WHERE order_no=?",
                BigDecimal.class, ORDER)).isEqualByComparingTo(reduced);
        assertThat(jdbc.queryForObject("SELECT released_amount FROM credit_reservation WHERE order_no=?",
                BigDecimal.class, ORDER)).isEqualByComparingTo(reduced);
        assertThat(jdbc.queryForObject("SELECT used_amount FROM credit_account WHERE id=68601", BigDecimal.class))
                .isEqualByComparingTo(used);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_movement WHERE order_no=? AND biz_type='RETURN_RELEASE'",
                Integer.class, ORDER)).isEqualTo(count);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_after_sale_adjustment WHERE order_no=?",
                Integer.class, ORDER)).isEqualTo(count);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_return_line WHERE order_no=?",
                Integer.class, ORDER)).isEqualTo(count);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_refund_txn WHERE order_no=?",
                Integer.class, ORDER)).isZero();
    }

    private void seed(long warehouse) {
        jdbc.update("INSERT INTO identity_user(id,user_no,display_name) VALUES(68101,'BUYER68101','账期买家')");
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,
                    discount_amount,payable_amount,status,credit_term_code,credit_term_days,created_at,completed_at,
                    current_price_version_no,freight_amount)
                VALUES (68201,'DD68201','CLUB','CREDIT','BUYER68101','CLUB68601',100,0,100,'COMPLETED','NET15',15,
                    UTC_TIMESTAMP()-INTERVAL 1 DAY,UTC_TIMESTAMP(),1,0)
                """);
        jdbc.update("""
                INSERT INTO contract_order_agreement(id,contract_no,order_no,club_code,template_code,template_version_no,
                    contract_amount,credit_days,due_date,status,signed_at,signer_user_no,sign_mode,signature_image,signed_pdf)
                SELECT 68202,'HT68201',o.order_no,o.club_code,'CT-15',1,o.payable_amount,o.credit_term_days,
                    DATE(o.created_at + INTERVAL 8 HOUR) + INTERVAL 15 DAY,'SIGNED',o.created_at - INTERVAL 1 SECOND,
                    o.user_no,'HANDWRITING',JSON_OBJECT('file_key','test/HT68201.png','url',''),
                    JSON_OBJECT('file_key','test/HT68201.pdf','url','')
                FROM trade_order o WHERE o.id=68201
                """);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (68203,'DD68201',1,'SYSTEM_QUOTE',100,1,100)
                """);
        jdbc.update("""
                INSERT INTO trade_order_item(id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,sku_spec_snapshot,
                    ordered_qty,shipped_qty,accepted_qty,unit_price,sale_quantity,sale_unit,sale_unit_price,
                    line_discount_amount,line_payable_amount)
                VALUES (68301,'DD68201','ZS41001','CHECK-GOODS','CHECK-A','分次退货','三件装',3,3,3,33.33,1,'CASE',100,0,100)
                """);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,due_date)
                SELECT 68501,'AR68501',order_no,club_code,contract_amount,due_date
                FROM contract_order_agreement WHERE id=68202
                """);
        jdbc.update("INSERT INTO credit_account(id,club_code,credit_limit,used_amount) VALUES(68601,'CLUB68601',500,100)");
        jdbc.update("INSERT INTO credit_reservation(id,order_no,account_id,reserved_amount) VALUES(68602,'DD68201',68601,100)");
        jdbc.update("""
                INSERT INTO credit_movement(id,account_id,order_no,biz_type,biz_no,delta_amount,after_used_amount)
                VALUES (68603,68601,'DD68201','RESERVE','DD68201',100,100)
                """);
        jdbc.update("""
                INSERT INTO supply_fulfillment_task(id,task_no,order_no,warehouse_id,status)
                VALUES (68401,'TASK68401','DD68201',?,'SHIPPED')
                """, warehouse);
        jdbc.update("""
                INSERT INTO supply_fulfillment_line(id,task_id,item_kind,source_line_id,sku_id,sku_code,product_name,quantity,shipped_qty)
                VALUES (68401,68401,'SALE',68301,8101,'CHECK-A','分次退货',3,3)
                """);
        jdbc.update("""
                INSERT INTO supply_shipment(id,shipment_no,task_id,order_no,warehouse_id,status,shipped_at)
                VALUES (68401,'SHIP68401',68401,'DD68201',?,'SHIPPED',UTC_TIMESTAMP())
                """, warehouse);
        jdbc.update("""
                INSERT INTO supply_shipment_item(id,shipment_id,order_item_id,sku_id,is_gift,shipped_qty)
                VALUES (68401,68401,68301,8101,0,3)
                """);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance(id,order_no,shipment_no,acceptance_no,accept_mode,confirmer_id,accepted_at)
                VALUES (68401,'DD68201','SHIP68401','YS68401','BUYER_CONFIRM',68101,UTC_TIMESTAMP())
                """);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance_item(id,acceptance_id,order_item_id,item_kind,accepted_qty)
                VALUES (68401,68401,68301,'SALE',3)
                """);
    }
}
