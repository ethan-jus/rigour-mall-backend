package com.rigour.mall.usecase.trade;

import com.rigour.mall.finance.api.OrderRefundSummary;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrderPaymentWarningsTest {
    private static final BigDecimal AMOUNT = new BigDecimal("221.62");
    private final OrderHead order = mock(OrderHead.class);
    private final LedgerBalance receipt = mock(LedgerBalance.class);
    private final LedgerTransaction payment;

    OrderPaymentWarningsTest() {
        var paid = LocalDateTime.of(2026, 12, 22, 10, 0);
        when(order.id()).thenReturn(1L);
        when(order.orderNo()).thenReturn("DD1");
        when(order.payableAmount()).thenReturn(AMOUNT);
        when(order.pricingVersion()).thenReturn(1);
        when(order.settlementMode()).thenReturn(OrderSettlementMode.CASH);
        when(order.workflowStatus()).thenReturn(OrderWorkflowStatus.CANCELLED);
        when(order.createdAt()).thenReturn(paid.minusMinutes(1));
        when(order.paidAt()).thenReturn(paid);
        when(order.closedAt()).thenReturn(paid.plusMinutes(1));
        when(receipt.orderNo()).thenReturn("DD1");
        when(receipt.receiptNo()).thenReturn("SK1");
        when(receipt.receiptChannel()).thenReturn("WECHAT");
        when(receipt.receiptTransactionNo()).thenReturn("WX1");
        when(receipt.originalAmount()).thenReturn(AMOUNT);
        when(receipt.amount()).thenReturn(AMOUNT);
        when(receipt.paidAmount()).thenReturn(AMOUNT);
        payment = new LedgerTransaction("DD1", "WX1", "WECHAT", AMOUNT, 1, paid,
                paid.plusMinutes(2), true, "ZF1", true);
    }

    @Test
    void listAndDetailsRetainOnlyTheExistingBusinessStatus() {
        assertThat(describe(true, false, BigDecimal.ZERO)).isEqualTo("退款渠道异常");
        assertThat(describe(false, true, BigDecimal.ZERO)).isEqualTo("退款处理中");
        assertThat(describe(false, false, BigDecimal.ZERO)).isNull();
        assertThat(describe(false, false, AMOUNT)).isEqualTo("已全额退款");
        assertThat(describe(true, false, AMOUNT.movePointLeft(1))).isEqualTo("已部分退款；退款渠道异常");
    }

    @Test
    void mismatchedPaymentDoesNotExposeChannelReconciliationInstructions() {
        when(order.pricingVersion()).thenReturn(2);
        assertThat(describe(true, false, BigDecimal.ZERO))
                .contains("退款渠道异常", "支付渠道流水异常").doesNotContain("只查单", "重发", "联系财务", "微信退款单已关闭");
    }

    private String describe(boolean failed, boolean pending, BigDecimal refunded) {
        var refund = new OrderRefundSummary(1L, refunded, pending, failed, false);
        return new OrderPaymentWarnings(Map.of(1L, refund), Map.of("DD1", List.of(payment)), Map.of("DD1", receipt))
                .describe(order, "PAID", null, Map.of());
    }
}
