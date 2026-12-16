package com.rigour.mall.usecase.finance.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class LedgerPolicyTest {
    private static final BigDecimal AMOUNT = new BigDecimal("180.00");

    @Test
    void cashUsesOneSuccessfulTransactionForCurrentPrice() {
        var balance = open(null);
        var order = order(OrderSettlementMode.CASH, null);
        var payment = transaction(AMOUNT, 2);
        assertThat(LedgerPolicy.collectible(balance, order, List.of())).isFalse();
        assertThat(LedgerPolicy.collectible(balance, order, List.of(payment, payment))).isFalse();
        assertThat(LedgerPolicy.collectible(balance, order, List.of(transaction(AMOUNT, 1)))).isFalse();
        assertThat(LedgerPolicy.collectible(balance, order, List.of(transaction(BigDecimal.ONE, 2)))).isFalse();
        assertThat(LedgerPolicy.collectible(balance, order, List.of(payment))).isTrue();
        when(order.workflowStatus()).thenReturn(OrderWorkflowStatus.CANCELLED);
        assertThat(LedgerPolicy.collectible(balance, order, List.of(payment))).isFalse();
    }

    @Test
    void creditRequiresReleaseAndOriginalClub() {
        var balance = open("CLUB-A");
        var order = order(OrderSettlementMode.CREDIT, "CLUB-A");
        assertThat(LedgerPolicy.collectible(balance, order, List.of())).isFalse();
        when(order.paymentStage()).thenReturn(OrderPaymentStage.RELEASED);
        assertThat(LedgerPolicy.collectible(balance, order, List.of())).isTrue();
        assertThat(LedgerPolicy.collectible(open("CLUB-B"), order, List.of())).isFalse();
        when(order.workflowStatus()).thenReturn(OrderWorkflowStatus.CLOSED);
        assertThat(LedgerPolicy.collectible(balance, order, List.of())).isFalse();
    }

    private static LedgerBalance open(String club) {
        return new LedgerBalance(1L, "AR", "DD", club, null, null, AMOUNT, BigDecimal.ZERO, null,
                LedgerStatus.OPEN, 1L, null, null, null, null, null);
    }

    private static LedgerTransaction transaction(BigDecimal amount, int version) {
        return new LedgerTransaction("DD", "WX0001", "WECHAT", amount, version, LocalDateTime.now());
    }

    private static OrderHead order(OrderSettlementMode mode, String club) {
        var order = mock(OrderHead.class);
        when(order.settlementMode()).thenReturn(mode);
        when(order.clubCode()).thenReturn(club);
        when(order.workflowStatus()).thenReturn(OrderWorkflowStatus.COMPLETED);
        when(order.payableAmount()).thenReturn(AMOUNT);
        when(order.pricingVersion()).thenReturn(2);
        return order;
    }
}
