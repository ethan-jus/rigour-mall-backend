package com.rigour.mall.usecase.finance.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LedgerPolicyTest {
    private static final BigDecimal AMOUNT = new BigDecimal("180.00");

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 16, 9, 0);

    /** 到期日仅决定账龄。未释放的订单和部分核销不能借提前收款重复记账。 */
    @ParameterizedTest(name = "{0}，{1}，已收{2}，单笔或批量可收={3}")
    @CsvSource({
            "TO_SHIP,OPEN,0,true", "PARTIAL_SHIPPED,OPEN,0,true", "SHIPPED,OPEN,0,true",
            "COMPLETED,OPEN,0,true", "COMPLETED,PARTIAL_PAID,20,false", "COMPLETED,PAID,180,false",
            "COMPLETED,CLOSED,0,false", "PENDING_PAY,OPEN,0,false", "PENDING_SIGN,OPEN,0,false",
            "CANCELLED,OPEN,0,false", "CLOSED,OPEN,0,false", "COMPLETED,OPEN,20,false"
    })
    void receiptEligibilityAcrossDatesAndLedgerStates(OrderWorkflowStatus state, LedgerStatus status,
                                                        BigDecimal received, boolean permitted) {
        var head = order(OrderSettlementMode.CREDIT, "CLUB-A");
        when(head.paymentStage()).thenReturn(OrderPaymentStage.RELEASED);
        when(head.workflowStatus()).thenReturn(state);
        var txn = transaction(AMOUNT, 2);
        for (int days : List.of(-60, 0, 30)) {
            var row = new LedgerBalance(1, "AR1", "DD", "CLUB-A", null, null,
                    AMOUNT, AMOUNT, received, NOW.toLocalDate().plusDays(days), status, 1L,
                    null, null, null, null, null, null, null, null, true);
            assertThat(LedgerPolicy.collectible(row, head, List.of())).isEqualTo(permitted);
            assertThat(LedgerPolicy.collectible(row, head, List.of(txn))).isEqualTo(permitted);
            assertThat(LedgerPolicy.collectible(row, head, List.of(txn, txn))).isFalse();
        }
    }

    @Test
    void cashUsesOneSuccessfulTransactionForCurrentPrice() {
        var balance = open(null);
        var order = order(OrderSettlementMode.CASH, null);
        var payment = transaction(AMOUNT, 2);
        when(order.createdAt()).thenReturn(NOW.minusMinutes(1));
        when(order.paidAt()).thenReturn(NOW);
        when(order.displayStatus()).thenReturn(OrderFulfillmentStatus.PENDING_OUTBOUND);
        assertThat(LedgerPolicy.cashMatched(balance, order, List.of(payment))).isFalse();
        when(order.paymentStage()).thenReturn(OrderPaymentStage.RELEASED);
        assertThat(LedgerPolicy.cashMatched(balance, order, List.of())).isFalse();
        assertThat(LedgerPolicy.cashMatched(balance, order, List.of(payment, payment))).isFalse();
        assertThat(LedgerPolicy.cashMatched(balance, order, List.of(transaction(AMOUNT, 1)))).isFalse();
        assertThat(LedgerPolicy.cashMatched(balance, order, List.of(transaction(BigDecimal.ONE, 2)))).isFalse();
        assertThat(LedgerPolicy.cashMatched(balance, order, List.of(payment))).isTrue();
        assertThat(LedgerPolicy.collectible(balance, order, List.of(payment))).isFalse();
        for (var invalid : List.of(
                new LedgerTransaction("DD", "WX", "WECHAT", AMOUNT, 2, NOW.plusSeconds(1), NOW, true, "ZF1", false),
                new LedgerTransaction("DD", "WX", "WECHAT", AMOUNT, 2, NOW.minusMinutes(2), NOW, true, "ZF1", false),
                new LedgerTransaction("DD", "WX", "WECHAT", AMOUNT, null, NOW, NOW, true, "ZF1", false),
                new LedgerTransaction("DD", "WX", "BANK_TRANSFER", AMOUNT, 2, NOW, NOW, true, "ZF1", false))) {
            assertThat(LedgerPolicy.cashMatched(balance, order, List.of(invalid))).isFalse();
        }
        when(order.payExpireAt()).thenReturn(NOW.minusSeconds(1));
        assertThat(LedgerPolicy.cashMatched(balance, order, List.of(payment))).isFalse();
        when(order.payExpireAt()).thenReturn(NOW);
        when(order.workflowStatus()).thenReturn(OrderWorkflowStatus.CANCELLED);
        assertThat(LedgerPolicy.cashMatched(balance, order, List.of(payment))).isFalse();
    }

    @Test
    void settledCashRemainsVerifiableDuringDatabaseClockRollback() {
        var order = order(OrderSettlementMode.CASH, null);
        when(order.paymentStage()).thenReturn(OrderPaymentStage.RELEASED);
        when(order.paidAt()).thenReturn(NOW);
        when(order.displayStatus()).thenReturn(OrderFulfillmentStatus.COMPLETED);
        when(order.payExpireAt()).thenReturn(NOW);
        var paid = new LedgerBalance(1L, "AR", "DD", null, null, null, AMOUNT, AMOUNT, AMOUNT, null,
                LedgerStatus.PAID, 2L, NOW.plusNanos(1000), "WX0001", "SK1", "WECHAT", null, null, null, null, true);
        var checked = NOW.minusNanos(111_128_000);
        var payment = new LedgerTransaction("DD", "WX0001", "WECHAT", AMOUNT, 2, NOW, checked, true, "ZF1", false);
        assertThat(LedgerPolicy.cashMatched(paid, order, List.of(payment))).isTrue();
        assertThat(LedgerPolicy.cashMatched(open(null), order, List.of(payment))).isFalse();
        var earlier = new LedgerBalance(1L, "AR", "DD", null, null, null, AMOUNT, AMOUNT, AMOUNT, null,
                LedgerStatus.PAID, 2L, NOW.minusNanos(1000), "WX0001", "SK1", "WECHAT", null, null, null, null, true);
        var unlinked = new LedgerBalance(1L, "AR", "DD", null, null, null, AMOUNT, AMOUNT, AMOUNT, null,
                LedgerStatus.PAID, 2L, NOW, null, null, null, null, null, null, null, true);
        assertThat(LedgerPolicy.cashMatched(earlier, order, List.of(payment))).isFalse();
        assertThat(LedgerPolicy.cashMatched(unlinked, order, List.of(payment))).isFalse();
        for (var invalid : List.of(
                new LedgerTransaction("DD", "WX0002", "WECHAT", AMOUNT, 2, NOW, checked, true, "ZF1", false),
                new LedgerTransaction("DD", "WX0001", "WECHAT", AMOUNT, 2, NOW.plusSeconds(1), checked, true, "ZF1", false),
                new LedgerTransaction("DD", "WX0001", "WECHAT", AMOUNT, 2, NOW, checked, false, "ZF1", false),
                new LedgerTransaction("DD", "WX0001", "WECHAT", AMOUNT, 1, NOW, checked, true, "ZF1", false))) {
            assertThat(LedgerPolicy.cashMatched(paid, order, List.of(invalid))).isFalse();
        }
        when(order.paidAt()).thenReturn(NOW.plusSeconds(1));
        assertThat(LedgerPolicy.cashMatched(paid, order, List.of(payment))).isFalse();
        when(order.paidAt()).thenReturn(NOW);
        when(order.payExpireAt()).thenReturn(NOW.minusNanos(1000));
        assertThat(LedgerPolicy.cashMatched(paid, order, List.of(payment))).isFalse();
    }

    @Test
    void creditRequiresReleaseAndOriginalClub() {
        var balance = open("CLUB-A");
        var order = order(OrderSettlementMode.CREDIT, "CLUB-A");
        assertThat(LedgerPolicy.collectible(balance, order, List.of())).isFalse();
        when(order.paymentStage()).thenReturn(OrderPaymentStage.RELEASED);
        assertThat(LedgerPolicy.collectible(balance, order, List.of())).isTrue();
        assertThat(LedgerPolicy.collectible(open("CLUB-B"), order, List.of())).isFalse();
        when(order.workflowStatus()).thenReturn(OrderWorkflowStatus.PENDING_PAY);
        assertThat(LedgerPolicy.collectionBlockReason(balance, order, List.of())).contains("未放行");
        when(order.workflowStatus()).thenReturn(OrderWorkflowStatus.PENDING_SIGN);
        assertThat(LedgerPolicy.collectible(balance, order, List.of())).isFalse();
        assertThat(LedgerPolicy.collectionBlockReason(balance, order, List.of())).contains("待签署");
        when(order.workflowStatus()).thenReturn(OrderWorkflowStatus.CLOSED);
        assertThat(LedgerPolicy.collectible(balance, order, List.of())).isFalse();
    }

    @Test
    void collectionReasonUsesTheSameEligibilityAsConfirmation() {
        var balance = open("CLUB-A");
        var order = order(OrderSettlementMode.CREDIT, "CLUB-A");
        var payment = transaction(AMOUNT, 2);
        assertThat(LedgerPolicy.collectionBlockReason(balance, order, List.of())).contains("未放行");
        when(order.paymentStage()).thenReturn(OrderPaymentStage.RELEASED);
        assertThat(LedgerPolicy.collectionBlockReason(balance, order, List.of(payment))).isNull();
        var missingPrice = new LedgerTransaction("DD", "WX", "WECHAT", AMOUNT, null, NOW, NOW, true, "ZF1", false);
        assertThat(LedgerPolicy.collectionBlockReason(balance, order, List.of(missingPrice))).contains("价格版本");
        for (var invalid : List.of(
                new LedgerTransaction("DD", "WX", "WECHAT", AMOUNT, 2, NOW, NOW, false, "ZF1", false),
                new LedgerTransaction("DD", "WX", "WECHAT", AMOUNT, 2, NOW.minusMinutes(2), NOW, true, "ZF1", false),
                new LedgerTransaction("DD", "WX", "WECHAT", AMOUNT, 2, NOW.plusSeconds(1), NOW, true, "ZF1", false))) {
            assertThat(LedgerPolicy.collectionBlockReason(balance, order, List.of(invalid))).contains("流水异常");
        }
        assertThat(LedgerPolicy.collectionBlockReason(balance, order, List.of(transaction(AMOUNT, 1)))).contains("价格版本");
        assertThat(LedgerPolicy.collectionBlockReason(balance, order, List.of(transaction(BigDecimal.ONE, 2)))).contains("金额");
        assertThat(LedgerPolicy.collectionBlockReason(balance, order, List.of(payment, payment))).contains("多笔");
        assertThat(LedgerPolicy.collectible(balance, order, List.of(payment, payment))).isFalse();
        assertThat(LedgerPolicy.collectionBlockReason(open("CLUB-B"), order, List.of())).contains("俱乐部");
    }

    @Test
    void inconsistentPartialReceiptCannotBeCollectedAsUnpaid() {
        var order = order(OrderSettlementMode.CREDIT, "CLUB-A");
        when(order.paymentStage()).thenReturn(OrderPaymentStage.RELEASED);
        var partial = new LedgerBalance(1L, "AR", "DD", "CLUB-A", null, null, AMOUNT, AMOUNT, BigDecimal.ZERO, null,
                LedgerStatus.PARTIAL_PAID, 1L, null, null, null, null, null, null, null, null, true);
        assertThat(LedgerPolicy.collectionBlockReason(partial, order, List.of())).contains("状态与已收金额不符");
        assertThat(LedgerPolicy.collectible(partial, order, List.of())).isFalse();
    }

    @Test
    void cancelledCashKeepsOnlyTheOriginalReceiptForDisplay() {
        var order = order(OrderSettlementMode.CASH, "CLUB-A");
        when(order.workflowStatus()).thenReturn(OrderWorkflowStatus.CANCELLED);
        when(order.paidAt()).thenReturn(NOW.minusSeconds(1));
        when(order.closedAt()).thenReturn(NOW);
        var paid = new LedgerBalance(1L, "AR", "DD", "CLUB-A", null, null, AMOUNT, AMOUNT, AMOUNT, null,
                LedgerStatus.PAID, 2L, NOW, "WX0001", "SK1", "WECHAT", null, null, null, null, true);
        var refund = new LedgerTransaction("DD", "WX0001", "WECHAT", AMOUNT, 2, NOW.minusSeconds(1),
                NOW, false, "ZF1", true);
        var failed = transaction(AMOUNT, 2);
        for (var item : List.of(refund, failed)) {
            var rows = List.of(item);
            assertThat(LedgerPolicy.cancelledCashReceipt(paid, order, rows)).isTrue();
            assertThat(LedgerPolicy.cashMatched(paid, order, rows)).isFalse();
            assertThat(LedgerPolicy.cashEvidence(paid, order, rows)).isFalse();
            assertThat(LedgerPolicy.collectible(paid, order, rows)).isFalse();
        }
        assertThat(LedgerPolicy.cancelledCashReceipt(paid, order, List.of(refund, failed))).isFalse();
        assertThat(LedgerPolicy.cancelledCashReceipt(open("CLUB-A"), order, List.of(refund))).isFalse();
        for (var invalid : List.of(transaction(BigDecimal.ONE, 2), transaction(AMOUNT, 1),
                new LedgerTransaction("DD", "WX0002", "WECHAT", AMOUNT, 2, NOW, NOW, true, "ZF1", false),
                new LedgerTransaction("DD", "WX0001", "WECHAT", AMOUNT, 2, NOW, NOW, false, "ZF1", false),
                new LedgerTransaction("DD", "WX0001", "WECHAT", AMOUNT, 2, NOW.plusSeconds(1),
                        NOW.plusSeconds(2), true, "ZF1", false))) {
            assertThat(LedgerPolicy.cancelledCashReceipt(paid, order, List.of(invalid))).isFalse();
        }
        when(order.closedAt()).thenReturn(null);
        assertThat(LedgerPolicy.cancelledCashReceipt(paid, order, List.of(refund))).isFalse();
        when(order.closedAt()).thenReturn(NOW);
        when(order.clubCode()).thenReturn("CLUB-B");
        assertThat(LedgerPolicy.cancelledCashReceipt(paid, order, List.of(refund))).isFalse();
        when(order.clubCode()).thenReturn("CLUB-A");
        when(order.workflowStatus()).thenReturn(OrderWorkflowStatus.CLOSED);
        assertThat(LedgerPolicy.cancelledCashReceipt(paid, order, List.of(refund))).isFalse();
    }

    private static LedgerBalance open(String club) {
        return new LedgerBalance(1L, "AR", "DD", club, null, null, AMOUNT, AMOUNT, BigDecimal.ZERO, null,
                LedgerStatus.OPEN, 1L, null, null, null, null, null, null, null, null, true);
    }

    private static LedgerTransaction transaction(BigDecimal amount, int version) {
        return new LedgerTransaction("DD", "WX0001", "WECHAT", amount, version, NOW, NOW, true, "ZF1", false);
    }

    private static OrderHead order(OrderSettlementMode mode, String club) {
        var order = mock(OrderHead.class);
        when(order.orderNo()).thenReturn("DD");
        when(order.createdAt()).thenReturn(NOW.minusMinutes(1));
        when(order.settlementMode()).thenReturn(mode);
        when(order.clubCode()).thenReturn(club);
        when(order.workflowStatus()).thenReturn(OrderWorkflowStatus.COMPLETED);
        when(order.payableAmount()).thenReturn(AMOUNT);
        when(order.pricingVersion()).thenReturn(2);
        return order;
    }
}
