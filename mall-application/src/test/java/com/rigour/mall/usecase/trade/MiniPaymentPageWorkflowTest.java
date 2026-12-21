package com.rigour.mall.usecase.trade;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.AdminHttpTestSupport;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.trade.api.MemberOrders;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** 与原先的逐批财务核对及堆排序对照，覆盖跨页、空范围、关单、不同价格版本及异常流水。 */
class MiniPaymentPageWorkflowTest extends AdminHttpTestSupport {
    @Autowired MiniPaymentPageMapper pages;
    @Autowired MemberOrders members;
    @Autowired OrderFinanceReads finance;

    @Test
    void filteredPagesMatchAuthorizedFactsAndDelinquencyOrder() {
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,
                    discount_amount,payable_amount,status,created_at,cancelled_at,current_price_version_no)
                WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<221)
                SELECT 97000+n,CONCAT('DD',97000+n),'CLUB',IF(n<=210,'CREDIT','CASH'),IF(n=221,'OTHER','PAGER'),
                    IF(n=221,'CL-OTHER','CL-PAGE'),100,0,100,
                    CASE WHEN n<=210 THEN 'TO_SHIP' WHEN n IN (211,212) THEN 'CANCELLED'
                         WHEN n=213 THEN 'COMPLETED' ELSE 'PENDING_PAY' END,
                    TIMESTAMP('2026-01-01')+INTERVAL n SECOND,
                    IF(n IN (211,212),TIMESTAMP('2026-01-03'),NULL),1 FROM seq
                """);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                SELECT id,order_no,1,'SYSTEM_QUOTE',100,1,100 FROM trade_order WHERE user_no='PAGER'
                """);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,
                    adjusted_amount,received_amount,due_date,status)
                SELECT id,CONCAT('AR',id),order_no,club_code,100,IF(id=97005,100,0),IF(id=97004,100,0),
                    IF(id<=97003,'2026-01-02','2026-02-01'),
                    CASE id WHEN 97004 THEN 'PAID' WHEN 97005 THEN 'CLOSED' ELSE 'OPEN' END
                FROM trade_order WHERE user_no='PAGER' AND pay_mode='CREDIT'
                """);
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                SELECT id,CONCAT('ZF',id),IF(id=97218,LOWER(order_no),order_no),'WECHAT',IF(id=97216,'WX BAD',CONCAT('WX',id)),
                       IF(id=97217,99,100),'SUCCEEDED',IF(id=97212,'2026-01-04','2026-01-02'),IF(id=97215,2,1)
                FROM trade_order WHERE user_no='PAGER' AND pay_mode='CASH' AND id<97219
                """);
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                VALUES(97221,'ZF97221','DD97214','WECHAT','WX97221',100,'SUCCEEDED','2026-01-02',1)
                """);
        var today = LocalDate.of(2026, 1, 11);
        var all = members.candidates("PAGER", List.of(), filters(null, null), null, 0L, 500);
        assertThat(all).hasSize(220);
        for (var status : OrderPaymentStatus.values()) {
            var filter = filters(null, status);
            var expected = OrderPaymentMatch.matches(finance, filter, all);
            var query = new MiniPaymentPageMapper.Query(null, List.of("CL-PAGE"), filter, today, 0, 10);
            var first = pages.page(query);
            assertThat(first.total()).isEqualTo(expected.size());
            assertThat(first.items()).containsExactlyElementsOf(expected.stream().limit(10).map(OrderPaymentMatch::order).toList());
            assertThat(pages.page(new MiniPaymentPageMapper.Query(null, List.of(), filter, today, 0, 10)).total()).isZero();
            assertThat(pages.page(new MiniPaymentPageMapper.Query("PAGER", List.of(), filter, today, 999, 10)).items()).isEmpty();
        }
        var unpaid = filters(OrderSettlementMode.CREDIT, OrderPaymentStatus.UNPAID);
        var expected = new MiniPendingCreditPage(2, 10, today);
        OrderPaymentMatch.matches(finance, unpaid, all.subList(10, all.size())).forEach(expected::add);
        var page = pages.page(new MiniPaymentPageMapper.Query("PAGER", List.of(), unpaid, today, 2, 10));
        assertThat(page.total()).isEqualTo(208);
        assertThat(page.items()).extracting(OrderPaymentCandidate::id).startsWith(97001L, 97210L);
        assertThat(page.items()).containsExactlyElementsOf(expected.rows().stream().map(OrderPaymentMatch::order).toList());
    }

    private OrderReadFilters filters(OrderSettlementMode mode, OrderPaymentStatus payment) {
        return new OrderReadFilters("DD97", List.of(), List.of(), mode, null, payment, null, null, null, null);
    }
}
