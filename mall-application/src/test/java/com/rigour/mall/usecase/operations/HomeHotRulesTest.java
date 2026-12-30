package com.rigour.mall.usecase.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.contract.api.OrderAgreementFact;
import com.rigour.mall.contract.api.OrderContractReads;
import com.rigour.mall.finance.api.OrderCashPaymentRead;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.finance.api.OrderRefundSummary;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.operations.api.HomeHot.Draft;
import com.rigour.mall.operations.api.HomeHot.Manual;
import com.rigour.mall.operations.api.HomeHot.Phase;
import com.rigour.mall.operations.api.HomeHot.Status;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.TradeOrderReads.OrderSaleLine;
import com.rigour.mall.usecase.trade.OrderPaymentFacts;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HomeHotRulesTest {
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 1, 0, 0);
    private static final LocalDateTime END = START.plusHours(1);

    @Test
    void validatesManualDraftFields() {
        assertThat(draft("SP001", 1, 1, START, END).invalidField()).isNull();
        assertThat(draft("SP001", 9999, 2, START, END).invalidField()).isNull();
        assertThat(draft("中".repeat(40), 1, 1, START, END).invalidField()).isNull();
        for (String product : new String[] {null, "", "  ", "中".repeat(41)}) {
            assertThat(draft(product, 1, 1, START, END).invalidField()).isEqualTo("saleProductNo");
        }
        for (Integer row : new Integer[] {null, 0, 10000}) {
            assertThat(draft("SP001", row, 1, START, END).invalidField()).isEqualTo("rowNo");
        }
        for (Integer position : new Integer[] {null, 0, 3}) {
            assertThat(draft("SP001", 1, position, START, END).invalidField()).isEqualTo("position");
        }
        assertThat(draft("SP001", 1, 1, null, END).invalidField()).isEqualTo("startAt");
        assertThat(draft("SP001", 1, 1, LocalDateTime.of(999, 1, 1, 0, 0), END).invalidField())
                .isEqualTo("startAt");
        assertThat(draft("SP001", 1, 1, START, null).invalidField()).isEqualTo("endAt");
        assertThat(draft("SP001", 1, 1, START, START).invalidField()).isEqualTo("endAt");
        assertThat(draft("SP001", 1, 1, START, START.minusSeconds(1)).invalidField()).isEqualTo("endAt");
        assertThat(draft("SP001", 1, 1, START, LocalDateTime.of(10000, 1, 1, 0, 0)).invalidField())
                .isEqualTo("endAt");
    }

    @Test
    void manualStatusAndPhaseKeepScheduleSeparateFromVisibility() {
        var pending = manual(false, null);
        assertThat(pending.status()).isEqualTo(Status.PENDING);
        assertThat(pending.phase(START, true)).isEqualTo(Phase.PENDING);
        assertThat(pending.phase(START, false)).isEqualTo(Phase.PENDING);

        var disabled = manual(false, START);
        assertThat(disabled.status()).isEqualTo(Status.DISABLED);
        assertThat(disabled.phase(START, true)).isEqualTo(Phase.DISABLED);

        var enabled = manual(true, START);
        assertThat(enabled.status()).isEqualTo(Status.ENABLED);
        assertThat(enabled.phase(START.minusSeconds(1), true)).isEqualTo(Phase.SCHEDULED);
        assertThat(enabled.phase(START, true)).isEqualTo(Phase.ACTIVE);
        assertThat(enabled.phase(END.minusSeconds(1), true)).isEqualTo(Phase.ACTIVE);
        assertThat(enabled.phase(END, true)).isEqualTo(Phase.ENDED);
        assertThat(enabled.phase(START, false)).isEqualTo(Phase.INVALID);
        assertThat(enabled.phase(START.minusSeconds(1), false)).isEqualTo(Phase.INVALID);
    }

    @Test
    void legacyManualWithoutScheduleIsInvalidInsteadOfFailing() {
        var enabled = new Manual(2, "SP001", null, null, null, null, true, null, 1, START, 7L);
        assertThat(enabled.phase(START, true)).isEqualTo(Phase.INVALID);
        assertThat(enabled.phase(START, false)).isEqualTo(Phase.INVALID);
        var disabled = new Manual(3, "SP001", null, null, null, null, false, null, 1, START, 7L);
        assertThat(disabled.status()).isEqualTo(Status.PENDING);
        assertThat(disabled.phase(START, true)).isEqualTo(Phase.PENDING);
        var partial = new Manual(4, "SP001", 1, null, START, END, true, null, 1, START, 7L);
        assertThat(partial.phase(START, true)).isEqualTo(Phase.INVALID);
    }

    @Test
    void enabledManualMustBeOfflinedBeforeEditingAndVersionsMustMatch() {
        var enabled = manual(true, START);
        assertThatThrownBy(() -> enabled.requireEditable(1))
                .isInstanceOf(BizException.class)
                .extracting(ex -> ((BizException) ex).errorCode())
                .isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThatThrownBy(() -> manual(false, null).requireEditable(2))
                .isInstanceOf(BizException.class)
                .extracting(ex -> ((BizException) ex).errorCode())
                .isEqualTo(ErrorCode.VERSION_CONFLICT);
        manual(false, null).requireEditable(1);
        manual(false, START).requireEditable(1);
        assertThatThrownBy(() -> enabled.checkVersion(2))
                .isInstanceOf(BizException.class)
                .extracting(ex -> ((BizException) ex).errorCode())
                .isEqualTo(ErrorCode.VERSION_CONFLICT);
    }

    @Test
    void cashPaidRequiresReleaseOrVerifiedChannelPayment() {
        var paid = cashOrder(1, "DD1", new BigDecimal("100.00"), OrderPaymentStage.RELEASED, START, null);
        assertThat(OrderPaymentFacts.cashPaid(paid, null)).isTrue();
        var waiting = cashOrder(2, "DD2", new BigDecimal("100.00"), OrderPaymentStage.WAITING, null, null);
        assertThat(OrderPaymentFacts.cashPaid(waiting, null)).isFalse();

        var verified = cashPayment("DD2", new BigDecimal("100.00"), START.plusMinutes(5), START.plusMinutes(10));
        assertThat(OrderPaymentFacts.cashPaid(waiting, verified)).isTrue();
        assertThat(OrderPaymentFacts.cashPaid(waiting, cashPayment("DD2", new BigDecimal("99.00"),
                START.plusMinutes(5), START.plusMinutes(10)))).isFalse();

        var closed = new OrderPaymentCandidate(3, "DD3", OrderSettlementMode.CASH, new BigDecimal("100.00"),
                null, null, START, START.plusMinutes(30), null, 1);
        var closedPayment = cashPayment("DD3", new BigDecimal("100.00"), START.plusMinutes(5), START.plusMinutes(40));
        assertThat(OrderPaymentFacts.cashPaid(closed, closedPayment)).isTrue();

        assertThat(OrderPaymentFacts.cashPaid(closed, cashPayment("DD3", new BigDecimal("99.00"),
                START.plusMinutes(5), START.plusMinutes(40)))).isFalse();
        assertThat(OrderPaymentFacts.cashPaid(closed, cashPayment("DD3", new BigDecimal("100.00"),
                START.minusSeconds(1), START.plusMinutes(40)))).isFalse();
        assertThat(OrderPaymentFacts.cashPaid(closed, cashPayment("DD3", new BigDecimal("100.00"),
                START.plusMinutes(31), START.plusMinutes(40)))).isFalse();
        var wrongVersion = new OrderPaymentCandidate(3, "DD3", OrderSettlementMode.CASH, new BigDecimal("100.00"),
                null, null, START, START.plusMinutes(30), null, 2);
        assertThat(OrderPaymentFacts.cashPaid(wrongVersion, closedPayment)).isFalse();
    }

    @Test
    void fullRefundAndFullReductionAreExcludedButPartialRefundIsKept() {
        assertThat(OrderPaymentFacts.fullyRefunded(new BigDecimal("100.00"), new BigDecimal("100.00"))).isTrue();
        assertThat(OrderPaymentFacts.fullyRefunded(new BigDecimal("100.01"), new BigDecimal("100.00"))).isTrue();
        assertThat(OrderPaymentFacts.fullyRefunded(new BigDecimal("99.99"), new BigDecimal("100.00"))).isFalse();
        assertThat(OrderPaymentFacts.fullyRefunded(null, new BigDecimal("100.00"))).isFalse();

        var original = new BigDecimal("100.00");
        assertThat(OrderPaymentFacts.fullyReduced(receivable("CLOSED", "100.00", "0", "100.00"), original)).isTrue();
        assertThat(OrderPaymentFacts.fullyReduced(receivable("OPEN", "100.00", "0", "100.00"), original)).isFalse();
        assertThat(OrderPaymentFacts.fullyReduced(receivable("CLOSED", "100.00", "1.00", "100.00"), original)).isFalse();
        assertThat(OrderPaymentFacts.fullyReduced(receivable("CLOSED", "100.00", "0", "99.00"), original)).isFalse();
        assertThat(OrderPaymentFacts.fullyReduced(receivable("CLOSED", "90.00", "0", "90.00"), original)).isFalse();
        assertThat(OrderPaymentFacts.fullyReduced(null, original)).isFalse();
    }

    @Test
    void countsDistinctPaidOrdersPerSaleProductAndSkipsUnpaidOrFullyRefunded() {
        var orders = mock(TradeOrderReads.class);
        var finance = mock(OrderFinanceReads.class);
        var contracts = mock(OrderContractReads.class);
        var paidCash = cashOrder(1, "DD1", new BigDecimal("100.00"), OrderPaymentStage.RELEASED, START, null);
        var unpaidCash = cashOrder(2, "DD2", new BigDecimal("100.00"), OrderPaymentStage.WAITING, null, null);
        var refundedCash = cashOrder(3, "DD3", new BigDecimal("100.00"), OrderPaymentStage.RELEASED, START, null);
        var signedCredit = creditOrder(4, "DD4", new BigDecimal("200.00"));
        var unsignedCredit = creditOrder(5, "DD5", new BigDecimal("200.00"));
        var reducedCredit = creditOrder(6, "DD6", new BigDecimal("200.00"));
        var batch = List.of(paidCash, unpaidCash, refundedCash, signedCredit, unsignedCredit, reducedCredit);
        when(orders.paymentCandidates(any(OrderReadFilters.class), isNull(), eq(0L), anyInt())).thenReturn(batch);
        when(finance.cashPaymentsOnPage(any())).thenReturn(List.of());
        when(finance.refundsOnPage(any())).thenReturn(List.of(
                new OrderRefundSummary(3, new BigDecimal("100.00"), false, false, false)));
        when(finance.receivablesOnPage(any())).thenReturn(List.of(
                receivableFor(6, "CLOSED", "200.00", "0", "200.00")));
        when(contracts.agreementsOnPage(any())).thenReturn(List.of(
                agreement(4, "SIGNED", START.plusHours(2)),
                agreement(5, "PENDING", null),
                agreement(6, "SIGNED", START.plusHours(2))));
        when(orders.saleLines(List.of(1L, 4L))).thenReturn(List.of(
                new OrderSaleLine(1, "SP001"),
                new OrderSaleLine(4, "SP001"),
                new OrderSaleLine(4, "SP002")));

        var counts = new HotSalesStatistics(orders, finance, contracts).countsBySaleProduct();

        assertThat(counts).containsExactlyInAnyOrderEntriesOf(Map.of("SP001", 2L, "SP002", 1L));
    }

    @Test
    void advancesCursorAcrossBatchesAndMergesRepeatedProductCounts() {
        var orders = mock(TradeOrderReads.class);
        var finance = mock(OrderFinanceReads.class);
        var contracts = mock(OrderContractReads.class);
        var first = new ArrayList<OrderPaymentCandidate>();
        var firstIds = new ArrayList<Long>();
        for (int i = 1; i <= 500; i++) {
            first.add(cashOrder(i, "DD" + i, new BigDecimal("10.00"), OrderPaymentStage.RELEASED, START, null));
            firstIds.add((long) i);
        }
        var lastCreatedAt = START.plusMinutes(500);
        first.set(499, new OrderPaymentCandidate(500, "DD500", OrderSettlementMode.CASH, new BigDecimal("10.00"),
                OrderPaymentStage.RELEASED, START, lastCreatedAt, null, null, null));
        var second = List.of(new OrderPaymentCandidate(501, "DD501", OrderSettlementMode.CASH, new BigDecimal("10.00"),
                OrderPaymentStage.RELEASED, START, lastCreatedAt.minusSeconds(1), null, null, null));
        when(orders.paymentCandidates(any(OrderReadFilters.class), isNull(), eq(0L), eq(500))).thenReturn(first);
        when(orders.paymentCandidates(any(OrderReadFilters.class), eq(lastCreatedAt), eq(500L), eq(500)))
                .thenReturn(second);
        when(finance.cashPaymentsOnPage(any())).thenReturn(List.of());
        when(finance.refundsOnPage(any())).thenReturn(List.of());
        when(finance.receivablesOnPage(any())).thenReturn(List.of());
        when(contracts.agreementsOnPage(any())).thenReturn(List.of());
        var firstLines = new ArrayList<OrderSaleLine>();
        for (long id : firstIds) {
            firstLines.add(new OrderSaleLine(id, "SP001"));
        }
        when(orders.saleLines(firstIds)).thenReturn(firstLines);
        when(orders.saleLines(List.of(501L))).thenReturn(List.of(new OrderSaleLine(501, "SP001")));

        var counts = new HotSalesStatistics(orders, finance, contracts).countsBySaleProduct();

        assertThat(counts).containsExactly(Map.entry("SP001", 501L));
    }

    private static Draft draft(String product, Integer rowNo, Integer position, LocalDateTime start, LocalDateTime end) {
        return new Draft(product, rowNo, position, start, end);
    }

    private static Manual manual(boolean enabled, LocalDateTime firstEnabledAt) {
        return new Manual(1, "SP001", 1, 1, START, END, enabled, firstEnabledAt, 1, START, 7L);
    }

    private static OrderPaymentCandidate cashOrder(long id, String orderNo, BigDecimal payable,
                                                   OrderPaymentStage stage, LocalDateTime paidAt,
                                                   LocalDateTime closedAt) {
        return new OrderPaymentCandidate(id, orderNo, OrderSettlementMode.CASH, payable, stage, paidAt,
                START, closedAt, null, 1);
    }

    private static OrderPaymentCandidate creditOrder(long id, String orderNo, BigDecimal payable) {
        return new OrderPaymentCandidate(id, orderNo, OrderSettlementMode.CREDIT, payable,
                OrderPaymentStage.RELEASED, START, START, null, null, 1);
    }

    private static OrderCashPaymentRead cashPayment(String orderNo, BigDecimal amount, LocalDateTime paidAt,
                                                    LocalDateTime checkedAt) {
        return new OrderCashPaymentRead(orderNo, amount, paidAt, 1, 1, "CHANNEL-001", checkedAt);
    }

    private static OrderReceivableFact receivable(String status, String receivable, String received, String adjusted) {
        return new OrderReceivableFact(6, "AR1", status, new BigDecimal(receivable), new BigDecimal(adjusted),
                new BigDecimal(received), null, "CLUB1", null);
    }

    private static OrderReceivableFact receivableFor(long orderId, String status, String receivable,
                                                     String received, String adjusted) {
        return new OrderReceivableFact(orderId, "AR" + orderId, status, new BigDecimal(receivable),
                new BigDecimal(adjusted), new BigDecimal(received), null, "CLUB1", null);
    }

    private static OrderAgreementFact agreement(long orderId, String status, LocalDateTime signedAt) {
        return new OrderAgreementFact(orderId, status, null, "CLUB1", "U1", new BigDecimal("200.00"),
                signedAt, 30, false);
    }
}
