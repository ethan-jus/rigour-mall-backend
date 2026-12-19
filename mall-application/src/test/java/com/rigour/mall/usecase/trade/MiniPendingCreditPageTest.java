package com.rigour.mall.usecase.trade;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class MiniPendingCreditPageTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);

    @Test
    void oldestDelinquencyOnALaterBatchDisplacesRecentOrdersAcrossPages() {
        var first = new MiniPendingCreditPage(0, 2, TODAY);
        var second = new MiniPendingCreditPage(2, 2, TODAY);
        for (int i = 204; i > 0; i--) {
            var row = row(i, i == 1 ? -7 : i == 2 || i == 3 ? -4 : 0, "OPEN", OrderPaymentStage.RELEASED);
            first.add(row);
            second.add(row);
        }
        assertThat(first.rows()).extracting(r -> r.order().id()).containsExactly(1L, 3L);
        assertThat(second.rows()).extracting(r -> r.order().id()).containsExactly(2L, 204L);
    }

    @Test
    void onlyOverduePositiveOpenOrPartialBillsArePrioritized() {
        var page = new MiniPendingCreditPage(0, 10, TODAY);
        page.add(row(7, 4, "OPEN", OrderPaymentStage.RELEASED));
        page.add(row(6, 0, "OPEN", OrderPaymentStage.RELEASED));
        page.add(row(5, -5, "CLOSED", OrderPaymentStage.RELEASED));
        page.add(row(4, -5, "OPEN", OrderPaymentStage.WAITING));
        page.add(row(3, -5, "OPEN", OrderPaymentStage.RELEASED, BigDecimal.TEN));
        var awaiting = row(2, 0, "OPEN", OrderPaymentStage.WAITING);
        page.add(new OrderPaymentMatch(awaiting.order(), awaiting.status(), null));
        page.add(row(1, -2, "PARTIAL_PAID", OrderPaymentStage.RELEASED));
        assertThat(page.rows()).extracting(r -> r.order().id()).containsExactly(1L, 7L, 6L, 5L, 4L, 3L, 2L);
    }

    @Test
    void outstandingExcludesAdjustmentsAndInvalidBalances() {
        assertThat(MiniMemberOrders.outstandingAmount(null)).isNull();
        var stage = OrderPaymentStage.RELEASED;
        assertThat(MiniMemberOrders.outstandingAmount(row(1, 1, "PARTIAL_PAID", stage,
                BigDecimal.valueOf(2)).receivable())).isEqualByComparingTo("7");
        for (String state : java.util.List.of("CLOSED", "PAID")) {
            assertThat(MiniMemberOrders.outstandingAmount(row(2, 1, state, stage).receivable())).isNull();
        }
        assertThat(MiniMemberOrders.outstandingAmount(row(3, 1, "OPEN", stage, BigDecimal.TEN).receivable())).isNull();
    }

    private static OrderPaymentMatch row(long id, int days, String status, OrderPaymentStage stage) {
        return row(id, days, status, stage, BigDecimal.ZERO);
    }

    private static OrderPaymentMatch row(long id, int days, String status, OrderPaymentStage stage, BigDecimal adjusted) {
        var order = new OrderPaymentCandidate(id, "DD" + id, OrderSettlementMode.CREDIT, BigDecimal.TEN,
                stage, null, TODAY.atStartOfDay().plusMinutes(id / 2), null, null, null);
        var bill = new OrderReceivableFact(id, "AR" + id, status, BigDecimal.TEN,
                adjusted,
                "PARTIAL_PAID".equals(status) ? BigDecimal.ONE : BigDecimal.ZERO, TODAY.plusDays(days), null, null);
        return new OrderPaymentMatch(order, OrderPaymentStatus.UNPAID, bill);
    }
}
