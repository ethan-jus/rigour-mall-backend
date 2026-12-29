package com.rigour.mall.usecase.trade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPriceBaseLine;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderSubmissionDraft;
import com.rigour.mall.trade.api.OrderSubmissionItem;
import com.rigour.mall.usecase.finance.returns.ReturnSettlement;
import com.rigour.mall.usecase.finance.returns.ReturnSettlement.Processed;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 同一成交版本从下单、恢复折扣到单行退款应逐分一致。 */
class OrderPriceAllocationTest {
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal RATE = new BigDecimal("0.8");
    private static final BigDecimal TOTAL = new BigDecimal("30.03");
    private static final BigDecimal NET = new BigDecimal("24.02");
    private static final BigDecimal FIRST = new BigDecimal("10.02");
    private static final BigDecimal SECOND = new BigDecimal("20.01");

    @Test
    void clubDiscountMustReduceRoundedPayableIncludingFreight() {
        var order = org.mockito.Mockito.mock(OrderHead.class);
        org.mockito.Mockito.when(order.orderType()).thenReturn("CLUB");
        org.mockito.Mockito.when(order.goodsAmount()).thenReturn(new BigDecimal("0.10"));
        org.mockito.Mockito.when(order.freightAmount()).thenReturn(new BigDecimal("3.00"));
        org.mockito.Mockito.when(order.payableAmount()).thenReturn(new BigDecimal("3.07"));
        var same = OrderOperatingPolicy.payable(order, 6500);
        var lower = OrderOperatingPolicy.payable(order, 6400);
        assertThat(same).isEqualByComparingTo("3.07");
        assertThat(lower).isEqualByComparingTo("3.06");
        assertThat(OrderOperatingPolicy.validPrice(order, same)).isFalse();
        assertThat(OrderOperatingPolicy.validPrice(order, lower)).isTrue();
        org.mockito.Mockito.when(order.payableAmount()).thenReturn(lower);
        assertThat(OrderOperatingPolicy.validPrice(order, lower)).isFalse();
    }

    @Test
    void restoreAndSingleLineReturnKeepTheOriginalCent() {
        var items = List.of(new OrderPriceBaseLine(1, FIRST), new OrderPriceBaseLine(2, SECOND));
        var restored = ManageOrderOperations.allocate(items, TOTAL, NET, RATE);
        assertThat(restored.getFirst().amount()).isEqualByComparingTo("8.02");
        assertThat(restored.getLast().amount()).isEqualByComparingTo("16.00");
        var estimate = ReturnSettlement.estimate(
                new ReturnSettlement.Order("DD11", 3, OrderSettlementMode.CASH, NET, NET, Processed.NONE, ReturnSettlement.Credit.NONE),
                List.of(new ReturnSettlement.Line("DD11", 1, 3, "A", 1, 1, 1, FIRST, restored.getFirst().amount(), 1, Processed.NONE),
                        new ReturnSettlement.Line("DD11", 2, 3, "B", 1, 1, 1, SECOND, restored.getLast().amount(), 0, Processed.NONE)),
                new ReturnSettlement.Freight(ZERO, ZERO, Processed.NONE));
        assertThat(estimate.refund()).isEqualByComparingTo("8.02");
        assertThat(estimate.netReceivedAfter()).isEqualByComparingTo("16.00");
        // 仅有整单金额的历史记录仍按已保存的净额分配。
        assertThat(ManageOrderOperations.allocate(items, TOTAL, NET, null).getFirst().amount()).isEqualByComparingTo("8.01");
    }

    @Test
    void rejectShiftedCentEvenWhenTheOrderTotalMatches() {
        var items = List.of(item(1, FIRST, "8.02"), item(2, SECOND, "16.00"));
        var shifted = List.of(item(1, FIRST, "8.01"), item(2, SECOND, "16.01"));
        draft(items, OrderSettlementMode.CASH, NET).requireConsistentAmounts();
        assertThatThrownBy(() -> draft(shifted, OrderSettlementMode.CASH, NET).requireConsistentAmounts())
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> draft(items, OrderSettlementMode.CASH, TOTAL).requireConsistentAmounts())
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> draft(items, OrderSettlementMode.CREDIT, NET).requireConsistentAmounts())
                .isInstanceOf(BizException.class);
    }

    private static OrderSubmissionDraft draft(List<OrderSubmissionItem> items, OrderSettlementMode mode, BigDecimal payable) {
        return new OrderSubmissionDraft(1, "buyer", null, null, mode, "key", "request", "ticket", null, null,
                null, TOTAL, TOTAL.subtract(NET), ZERO, payable, null, null, null, null, null,
                items, List.of(), null, RATE, null, null);
    }

    private static OrderSubmissionItem item(long id, BigDecimal gross, String net) {
        var amount = new BigDecimal(net);
        return new OrderSubmissionItem(id, id, id, "SAL-170000000000" + id, "P" + id, "S" + id, "商品", "规格",
                "SINGLE", 1, 1, 1, gross, gross.subtract(amount), amount, "1", null, null, "件", "耗材", null);
    }
}
