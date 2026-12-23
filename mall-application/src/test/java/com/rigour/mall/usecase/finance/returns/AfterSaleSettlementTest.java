package com.rigour.mall.usecase.finance.returns;

import static java.math.BigDecimal.ZERO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.credit.api.ReturnCredits;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.finance.api.OrderReturns.Entry;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.TradeOrderRefunds;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleCommands;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
import com.rigour.mall.usecase.finance.InvoiceEligibility;
import com.rigour.mall.usecase.finance.ledger.CreditEvidence;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

class AfterSaleSettlementTest {
    private static final String ORDER = "DD1";
    private static final String CASE = "SH2";
    private static final BigDecimal VALUE = new BigDecimal("90.00");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 21, 9, 0);
    private final TradeOrderAdministration locks = mock(TradeOrderAdministration.class);
    private final TradeOrderReads orders = mock(TradeOrderReads.class);
    private final AfterSaleCases cases = mock(AfterSaleCases.class);
    private final ReturnCredits credits = mock(ReturnCredits.class);
    private final CreditEvidence contracts = mock(CreditEvidence.class);
    private final FinanceLedgers ledgers = mock(FinanceLedgers.class);
    private final InvoiceEligibility invoices = mock(InvoiceEligibility.class);
    private final OrderReturns returns = mock(OrderReturns.class);
    private final IdGenerator ids = mock(IdGenerator.class);
    private final TradeOrderRefunds refunds = mock(TradeOrderRefunds.class);
    private final SalesReturns sales = new SalesReturns(orders, locks, cases, ledgers, mock(OrderFinanceReads.class),
            returns, credits, ids, contracts, refunds, invoices);
    private final AfterSaleSettlement settlement = new AfterSaleSettlement(sales, returns, cases);

    @Test
    void paidOrderCannotBeCancelledBeforeTheVerifiedPaymentTime() {
        var order = new OrderHead(1, ORDER, "BUYER", "CLUB", "CLUB", OrderSettlementMode.CASH, OrderWorkflowStatus.TO_SHIP,
                OrderFulfillmentStatus.PENDING_OUTBOUND, OrderPaymentStage.RELEASED, VALUE, ZERO, VALUE, null, null, 1,
                NOW.minusHours(1), NOW, null, null, null, null, null, null, ZERO, null, 15, null, null, 1);
        when(ledgers.confirmed("AR3")).thenReturn(true);
        for (boolean lock : List.of(false, true)) {
            when(ledgers.receivableByOrder(ORDER, lock)).thenReturn(bill(LedgerStatus.PAID, VALUE, VALUE));
            when(ledgers.collectionTransactions(List.of(ORDER), lock)).thenReturn(List.of(
                    new LedgerTransaction(ORDER, "WX-1", "WECHAT", VALUE, 1, NOW, NOW.minusNanos(1000),
                            true, "ZF4", false)));
            if (lock) {
                assertThatThrownBy(() -> sales.canCancelPaid(order, true))
                        .isInstanceOf(BizException.class).hasMessageContaining("系统时间早于原付款时间");
            } else {
                assertThat(sales.canCancelPaid(order, false)).isFalse();
            }
            when(ledgers.collectionTransactions(List.of(ORDER), lock)).thenReturn(List.of(
                    new LedgerTransaction(ORDER, "WX-1", "WECHAT", VALUE, 1, NOW, NOW, true, "ZF4", false)));
            assertThat(sales.canCancelPaid(order, lock)).isTrue();
        }
        verifyNoInteractions(ids, refunds);
    }

    @Test
    void requiresReceiptFromCurrentAttemptAndOriginalPaymentToClose() {
        inspected(OrderSettlementMode.CASH);
        var bill = bill(LedgerStatus.PAID, VALUE, VALUE);
        when(ledgers.receivableByOrder(ORDER, true)).thenReturn(bill);
        when(ledgers.confirmed("AR3")).thenReturn(true);
        when(ledgers.collectionTransactions(List.of(ORDER), true)).thenReturn(List.of(
                new LedgerTransaction(ORDER, "WX-1", "WECHAT", VALUE, 1, NOW.minusHours(1), NOW,
                        false, "ZF4", true)));
        when(returns.payments(ORDER)).thenReturn(List.of(
                new OrderReturns.Payment(4, "ZF4", "WX-1", 1, VALUE, NOW.minusHours(1))));
        when(returns.entries(ORDER)).thenReturn(List.of(refund("SUCCEEDED", NOW, "WX-RET")));
        assertThat(settlement.status(ORDER, CASE).status()).isEqualTo("REFUNDED");
        assertThatCode(() -> settlement.verifyClose(ORDER, CASE)).doesNotThrowAnyException();

        for (var incomplete : List.of(refund("PROCESSING", NOW, "WX-RET"),
                refund("SUCCEEDED", NOW.minusSeconds(1), "WX-RET"), refund("SUCCEEDED", NOW, null))) {
            when(returns.entries(ORDER)).thenReturn(List.of(incomplete));
            assertThat(settlement.status(ORDER, CASE).status()).isEqualTo("REVIEW");
            assertThatThrownBy(() -> settlement.verifyClose(ORDER, CASE)).isInstanceOf(BizException.class);
        }
        when(returns.entries(ORDER)).thenReturn(List.of(refund("SUCCEEDED", NOW, "WX-RET")));
        when(returns.payments(ORDER)).thenReturn(List.of(
                new OrderReturns.Payment(9, "ZF9", "WX-1", 1, VALUE, NOW.minusHours(1))));
        assertThatThrownBy(() -> settlement.verifyClose(ORDER, CASE)).hasMessageContaining("原支付");
    }

    @Test
    void collectedCreditRequiresOriginalReceiptAndMatchingChannelAfterRefund() {
        inspected(OrderSettlementMode.CREDIT);
        when(ledgers.receivableByOrder(ORDER, true)).thenReturn(bill(LedgerStatus.PAID, VALUE, VALUE));
        when(ledgers.confirmed("AR3")).thenReturn(true);
        when(credits.find(ORDER, true)).thenReturn(new ReturnCredits.Hold("CLUB", VALUE, VALUE));
        when(returns.payments(ORDER)).thenReturn(List.of(
                new OrderReturns.Payment(4, "ZF4", "WX-1", 1, VALUE, NOW.minusHours(1))));
        when(returns.entries(ORDER)).thenReturn(List.of(refund("SUCCEEDED", NOW, "WX-RET")));
        when(ledgers.collectionTransactions(List.of(ORDER), true)).thenReturn(List.of(
                new LedgerTransaction(ORDER, "WX-1", "WECHAT", VALUE, 1, NOW.minusHours(1), NOW,
                        false, "ZF4", true)));
        assertThatCode(() -> settlement.verifyClose(ORDER, CASE)).doesNotThrowAnyException();

        for (var invalid : List.of(
                new LedgerTransaction(ORDER, "WX-1", "BANK_TRANSFER", VALUE, 1, NOW.minusHours(1), NOW,
                        false, "ZF4", true),
                new LedgerTransaction(ORDER, "WX-1", "WECHAT", VALUE, 1, NOW.minusHours(1), NOW,
                        false, "ZF4", false))) {
            when(ledgers.collectionTransactions(List.of(ORDER), true)).thenReturn(List.of(invalid));
            assertThatThrownBy(() -> settlement.verifyClose(ORDER, CASE)).hasMessageContaining("账期收款流水");
        }
    }

    @Test
    void neverClosesOnPendingOrFailedRefundAndKeepsOriginalTicketOnReplay() {
        inspected(OrderSettlementMode.CASH);
        assertThat(settlement.status(ORDER, CASE)).isEqualTo(AfterSaleSettlement.notPosted());
        assertThatThrownBy(() -> settlement.verifyClose(ORDER, CASE)).hasMessageContaining("尚未完成");
        for (String status : List.of("PENDING", "PROCESSING", "FAILED")) {
            var entry = new Entry(10, ORDER, CASE, "AR3", "REFUND_CASH", VALUE, "PENDING", "TK5", "ZF4",
                    null, status, VALUE, null, 1, status, "PENDING".equals(status) ? null : NOW,
                    "FAILED".equals(status) ? "DECLINED" : null);
            when(returns.entries(ORDER)).thenReturn(List.of(entry));
            var result = settlement.settle(ORDER, CASE);
            assertThat(result.status()).isEqualTo("FAILED".equals(status) ? "FAILED" : "PENDING");
            assertThat(result.refundNo()).isEqualTo("TK5");
            assertThat(result.amount()).isEqualByComparingTo(VALUE);
            assertThatThrownBy(() -> settlement.verifyClose(ORDER, CASE)).hasMessageContaining("尚未完成");
        }
    }

    @Test
    void fullyAdjustedCreditNeedsMatchingHoldInspectionAndNoInvoice() {
        var order = inspected(OrderSettlementMode.CREDIT);
        var bill = bill(LedgerStatus.CLOSED, ZERO, ZERO);
        when(ledgers.receivableByOrder(ORDER, true)).thenReturn(bill);
        when(credits.find(ORDER, true)).thenReturn(new ReturnCredits.Hold("CLUB", VALUE, VALUE));
        when(returns.entries(ORDER)).thenReturn(List.of(adjustment()));
        assertThat(settlement.status(ORDER, CASE).status()).isEqualTo("ADJUSTED");
        assertThatCode(() -> settlement.verifyClose(ORDER, CASE)).doesNotThrowAnyException();
        verify(contracts).check(order, bill, true);
        assertThatThrownBy(() -> sales.quote(ORDER, java.util.Map.of(6L, 1), true)).hasMessageContaining("原单账款");

        when(invoices.blocksRefund(order)).thenReturn(true);
        assertThatThrownBy(() -> settlement.verifyClose(ORDER, CASE)).hasMessageContaining("发票");
        when(invoices.blocksRefund(order)).thenReturn(false);
        when(credits.find(ORDER, true)).thenReturn(new ReturnCredits.Hold("CLUB", VALUE, ZERO));
        assertThatThrownBy(() -> settlement.verifyClose(ORDER, CASE)).hasMessageContaining("占额");
        when(credits.find(ORDER, true)).thenReturn(new ReturnCredits.Hold("CLUB", VALUE, VALUE));
        when(returns.parts(ORDER)).thenReturn(List.of(new OrderReturns.Part(7, ORDER, CASE, 6, 1, 1, VALUE)));
        assertThatThrownBy(() -> settlement.verifyClose(ORDER, CASE)).hasMessageContaining("实收");
        when(returns.parts(ORDER)).thenReturn(List.of());
        assertThatThrownBy(() -> settlement.verifyClose(ORDER, CASE)).hasMessageContaining("缺少退货分摊");
    }

    @Test
    void ambiguousCaseAndCancellationCannotBePresentedAsPostedReturns() {
        var cancellation = new Entry(12, ORDER, null, "AR3", "CANCEL_REFUND", VALUE, "PENDING",
                "TK8", "ZF4", null, "PENDING", VALUE);
        when(returns.entries(ORDER)).thenReturn(List.of(cancellation, adjustment(), adjustment()));
        var statuses = settlement.statuses(ORDER);
        assertThat(statuses).containsOnlyKeys(CASE);
        assertThat(statuses.get(CASE).status()).isEqualTo("REVIEW");
        assertThat(statuses.get(CASE).amount()).isNull();
        verify(returns).entries(ORDER);
    }

    @Test
    void giftOrderSettlesQualifiedReturnAndCreatesRefund() {
        inspected(OrderSettlementMode.CASH);
        when(orders.lines(1)).thenReturn(List.of(saleLine(), giftLine()));
        when(returns.entries(ORDER)).thenReturn(List.of());
        when(returns.parts(ORDER)).thenReturn(List.of());
        when(ledgers.receivableByOrder(ORDER, true)).thenReturn(bill(LedgerStatus.PAID, VALUE, VALUE));
        when(ledgers.confirmed("AR3")).thenReturn(true);
        when(ledgers.collectionTransactions(List.of(ORDER), true)).thenReturn(List.of(
                new LedgerTransaction(ORDER, "WX-1", "WECHAT", VALUE, 1, NOW.minusHours(1), NOW,
                        false, "ZF4", true)));
        when(returns.payments(ORDER)).thenReturn(List.of(
                new OrderReturns.Payment(4, "ZF4", "WX-1", 1, VALUE, NOW.minusHours(1))));
        when(ids.nextId()).thenReturn(100L, 101L, 102L, 103L);
        when(returns.reserve(anyLong(), any())).thenReturn(1);
        when(returns.startAttempt(anyLong(), anyString(), anyInt())).thenReturn(1);
        when(returns.addPart(any())).thenReturn(1);
        when(returns.addEntry(any())).thenReturn(1);
        when(refunds.save(any())).thenReturn(1);

        var result = sales.settle(ORDER, CASE);

        assertThat(result.status()).isEqualTo("PENDING");
        assertThat(result.refundNo()).isEqualTo("TK100");
        assertThat(result.paymentNo()).isEqualTo("ZF4");
        assertThat(result.amount()).isEqualByComparingTo(VALUE);
        var entry = ArgumentCaptor.forClass(Entry.class);
        var saved = ArgumentCaptor.forClass(Entry.class);
        verify(returns, times(1)).reserve(eq(100L), entry.capture());
        verify(returns, times(1)).addEntry(saved.capture());
        assertThat(saved.getValue()).isEqualTo(entry.getValue());
        assertThat(entry.getValue().id()).isEqualTo(101L);
        assertThat(entry.getValue().kind()).isEqualTo("REFUND_CASH");
        assertThat(entry.getValue().status()).isEqualTo("PENDING");
        assertThat(entry.getValue().refundNo()).isEqualTo("TK100");
        assertThat(entry.getValue().paymentNo()).isEqualTo("ZF4");
        assertThat(entry.getValue().amount()).isEqualByComparingTo(VALUE);
        verify(returns, times(1)).startAttempt(eq(103L), eq("TK100"), eq(1));
        verify(returns, times(1)).addPart(any());
        verify(returns).addPart(new OrderReturns.Part(102L, ORDER, CASE, 6, 1, 2, VALUE));
    }

    @Test
    void giftCaseIsRejectedAtSettlement() {
        inspected(OrderSettlementMode.CASH);
        when(orders.lines(1)).thenReturn(List.of(saleLine(), giftLine()));
        when(returns.entries(ORDER)).thenReturn(List.of());
        when(cases.items(List.of(ORDER))).thenReturn(List.of(new AfterSaleCases.Item(8, CASE, ORDER, "SHIP1", "GIFT",
                7, "GIFT-SKU", 1L, 2, 2, 2, "DONE", "INSPECTING", "RETURN_REFUND", "BUYER", null, null, null)));

        assertThatThrownBy(() -> sales.settle(ORDER, CASE)).hasMessageContaining("退货商品与原订单规格不符");
    }

    @Test
    void giftOrderClosesAfterPostedAdjustment() {
        inspected(OrderSettlementMode.CREDIT);
        when(orders.lines(1)).thenReturn(List.of(saleLine(), giftLine()));
        when(ledgers.receivableByOrder(ORDER, true)).thenReturn(bill(LedgerStatus.CLOSED, ZERO, ZERO));
        when(credits.find(ORDER, true)).thenReturn(new ReturnCredits.Hold("CLUB", VALUE, VALUE));
        when(returns.entries(ORDER)).thenReturn(List.of(adjustment()));
        when(returns.parts(ORDER)).thenReturn(List.of(new OrderReturns.Part(7, ORDER, CASE, 6, 1, 2, VALUE)));

        assertThat(settlement.status(ORDER, CASE).status()).isEqualTo("ADJUSTED");
        assertThatCode(() -> settlement.verifyClose(ORDER, CASE)).doesNotThrowAnyException();
    }

    @Test
    void buyerDoesNotSeeUnverifiedSuccessOrNumbersOnMissingOrConflictingReceipts() {
        inspected(OrderSettlementMode.CASH);
        var queries = mock(AfterSaleQueries.class);
        var buyer = new BuyerReturns(queries, mock(AfterSaleCommands.class), cases, sales, returns);
        var good = refund("SUCCEEDED", NOW, "WX-RET");
        for (var records : List.of(List.of(refund("PROCESSING", NOW, "WX-RET")),
                List.of(refund("SUCCEEDED", NOW.minusSeconds(1), "WX-RET")),
                List.of(refund("SUCCEEDED", NOW, null)), List.of(good, good))) {
            when(returns.entries(ORDER)).thenReturn(records);
            assertThat(buyer.progress(1, ORDER)).containsExactly(
                    new BuyerReturns.Progress(CASE, "INSPECTING", "REVIEW", null, null, null));
        }
        verify(queries, times(4)).options(AfterSaleAccess.buyer(1), ORDER);
    }

    @Test
    void reviewQueueDoesNotOverrideAnExistingPostingOrExposeAnotherOrder() {
        var queries = mock(AfterSaleQueries.class);
        var buyer = new BuyerReturns(queries, mock(AfterSaleCommands.class), cases, sales, returns);
        when(cases.heads(ORDER)).thenReturn(List.of(
                head(2, ORDER, "RETURN_REFUND", "INSPECTING"),
                head(3, ORDER, "RETURN_REFUND", "INSPECTING"),
                head(4, ORDER, "RETURN_REFUND", "INSPECTING"),
                head(5, ORDER, "EXCHANGE", "INSPECTING"),
                head(6, ORDER, "RETURN_REFUND", "PENDING_REVIEW"),
                head(7, "DD8", "RETURN_REFUND", "INSPECTING")));
        when(returns.entries(ORDER)).thenReturn(List.of(refund("SUCCEEDED", NOW, "WX-RET")));
        when(returns.reviewPostings(eq(ORDER), any())).thenReturn(List.of(CASE, "SH3", "SH5", "SH6", "SH7"));
        assertThat(buyer.progress(1, ORDER)).containsExactly(
                new BuyerReturns.Progress(CASE, "INSPECTING", "SUCCEEDED", "TK5", VALUE, ZERO),
                new BuyerReturns.Progress("SH3", "INSPECTING", "REVIEW", null, null, null),
                new BuyerReturns.Progress("SH4", "INSPECTING", "NOT_POSTED", null, null, null),
                new BuyerReturns.Progress("SH6", "PENDING_REVIEW", "NOT_POSTED", null, null, null));
        var statuses = settlement.statuses(ORDER);
        assertThat(statuses).containsOnlyKeys(CASE, "SH3");
        assertThat(statuses.get(CASE).status()).isEqualTo("REFUNDED");
        assertThat(statuses.get("SH3").message()).contains("已转财务核实");
        assertThat(statuses.get("SH3").status()).isEqualTo("NOT_POSTED");
        verify(returns, times(2)).reviewPostings(eq(ORDER), org.mockito.ArgumentMatchers.argThat(
                list -> list.size() == 2 && list.containsAll(List.of("SH3", "SH4"))));
    }

    @Test
    void inspectionDifferenceOnlyExplainsTheAffectedUnpostedPurchase() {
        when(cases.heads(ORDER)).thenReturn(List.of(
                head(1, ORDER, "RETURN_REFUND", "INSPECTING"),
                head(2, ORDER, "RETURN_REFUND", "INSPECTING"),
                head(3, ORDER, "RETURN_REFUND", "INSPECTING"),
                head(4, ORDER, "EXCHANGE", "INSPECTING"),
                head(5, ORDER, "RETURN_REFUND", "INSPECTING")));
        when(returns.reviewPostings(eq(ORDER), org.mockito.ArgumentMatchers.anyList())).thenReturn(List.of("SH3"));
        when(cases.items(List.of(ORDER))).thenReturn(List.of(
                difference(1, ORDER, "SALE"), difference(2, ORDER, "GIFT"), difference(3, ORDER, "SALE"),
                difference(4, ORDER, "SALE"), difference(5, "OTHER", "SALE")));
        var result = settlement.statuses(ORDER);
        assertThat(result).containsOnlyKeys("SH1", "SH3");
        assertThat(result.get("SH1")).isEqualTo(new AfterSaleSettlement.Result(
                "NOT_POSTED", null, null, "实购商品退货核收有差异，请先核实，尚未清算"));
        assertThat(result.get("SH3").message()).contains("已转财务核实");
        verify(cases).items(List.of(ORDER));
    }

    private static AfterSaleCases.Item difference(long id, String order, String kind) {
        return new AfterSaleCases.Item(id, "SH" + id, order, "SHIP1", kind, id, "SKU", id,
                10, 10, 8, "DIFFERENCE", "INSPECTING", "RETURN_REFUND", "BUYER", "短收", null, null);
    }

    private static AfterSaleCases.Head head(long id, String order, String type, String status) {
        return new AfterSaleCases.Head(id, "SH" + id, order, "BUYER", type, "BUYER", status,
                "退货", null, 4, null, null, "CLUB");
    }

    @Test
    void reviewQueueAloneCannotConfirmAnAdjustmentOrAuthorizeClosure() {
        inspected(OrderSettlementMode.CASH);
        when(returns.reviewPostings(ORDER, List.of(CASE))).thenReturn(List.of(CASE));
        var display = settlement.status(ORDER, CASE);
        assertThat(display.status()).isEqualTo("NOT_POSTED");
        assertThat(display.message()).contains("已转财务核实");
        assertThatThrownBy(() -> settlement.verifyClose(ORDER, CASE)).hasMessageContaining("尚未完成");
        var service = new AfterSaleSettlement(mock(SalesReturns.class), returns, cases);
        assertThatThrownBy(() -> service.settle(ORDER, CASE)).isInstanceOf(BizException.class);
        when(returns.entries(ORDER)).thenReturn(List.of(adjustment()));
        assertThat(settlement.status(ORDER, CASE).status()).isEqualTo("ADJUSTED");
        when(returns.entries(ORDER)).thenReturn(List.of(adjustment(), adjustment()));
        assertThat(settlement.status(ORDER, CASE).status()).isEqualTo("REVIEW");
        verify(returns).reviewPostings(ORDER, List.of(CASE));
    }

    @Test
    void buyerDoesNotMergeProcessingWithPendingOrUnpaidCreditWithRealRefund() {
        inspected(OrderSettlementMode.CASH);
        var buyer = new BuyerReturns(mock(AfterSaleQueries.class), mock(AfterSaleCommands.class), cases, sales, returns);
        assertThat(buyer.progress(1, ORDER)).containsExactly(
                new BuyerReturns.Progress(CASE, "INSPECTING", "NOT_POSTED", null, null, null));
        for (var status : List.of("PENDING", "PROCESSING", "FAILED", "SUCCEEDED")) {
            var entry = "SUCCEEDED".equals(status) ? refund(status, NOW, "WX-RET")
                    : new Entry(10, ORDER, CASE, "AR3", "REFUND_CASH", VALUE, "PENDING", "TK5", "ZF4",
                    null, status, VALUE, null, 1, status, "PENDING".equals(status) ? null : NOW,
                    "FAILED".equals(status) ? "DECLINED" : null);
            when(returns.entries(ORDER)).thenReturn(List.of(entry));
            assertThat(buyer.progress(1, ORDER)).containsExactly(
                    new BuyerReturns.Progress(CASE, "INSPECTING", status, "TK5", VALUE, ZERO));
        }
        when(returns.entries(ORDER)).thenReturn(List.of(adjustment()));
        assertThat(buyer.progress(1, ORDER)).containsExactly(
                new BuyerReturns.Progress(CASE, "INSPECTING", "COMPLETED", null, ZERO, VALUE));
    }

    @Test
    void retriesOnlyConfirmedFailureAndDoesNotCountAReplayedSuccessTwice() {
        var order = inspected(OrderSettlementMode.CASH);
        var first = new SalesReturns.Attempt(ORDER, "TK5", "ZF4", VALUE, 1);
        var second = new SalesReturns.Attempt(ORDER, "TK5", "ZF4", VALUE, 2);
        var failed = new Entry(10, ORDER, CASE, "AR3", "REFUND_CASH", VALUE, "PENDING", "TK5", "ZF4",
                null, "FAILED", VALUE, null, 1, "FAILED", NOW.minusMinutes(5), "DECLINED");
        var pending = new Entry(10, ORDER, CASE, "AR3", "REFUND_CASH", VALUE, "PENDING", "TK5", "ZF4",
                null, "PENDING", VALUE, null, 2, "PENDING", null, null);
        when(returns.entries(ORDER)).thenReturn(List.of(failed));
        when(invoices.blocksRefund(order)).thenReturn(true);
        assertThatThrownBy(() -> sales.retry(first)).hasMessageContaining("关联发票");
        verifyNoInteractions(refunds);
        when(invoices.blocksRefund(order)).thenReturn(false);
        when(ledgers.receivableByOrder(ORDER, true)).thenReturn(bill(LedgerStatus.PAID, VALUE, VALUE));
        when(ledgers.confirmed("AR3")).thenReturn(true);
        when(returns.payments(ORDER)).thenReturn(List.of(
                new OrderReturns.Payment(4, "ZF4", "WX-1", 1, VALUE, NOW.minusHours(1))));
        when(returns.changeStatus(failed, "PENDING")).thenReturn(1);
        when(ids.nextId()).thenReturn(100L);
        when(returns.startAttempt(100L, "TK5", 2)).thenReturn(1);
        when(refunds.save(any())).thenReturn(1);
        when(returns.entries(ORDER)).thenReturn(List.of(failed)).thenReturn(List.of(pending));
        var retried = sales.retry(first);
        assertThat(retried.attempt()).isEqualTo(second);
        assertThat(sales.retry(first)).isEqualTo(retried);
        verify(returns).startAttempt(anyLong(), anyString(), anyInt());
        assertThatThrownBy(() -> sales.retry(second)).isInstanceOfSatisfying(BizException.class, error -> {
            assertThat(error.httpStatus()).isEqualTo(409);
            assertThat(error.reason().number()).isEqualTo("72000173");
            assertThat(error.getMessage()).isEqualTo("仅已核实失败且未出款的退款可重试，请联系财务核对");
        });
        var at = NOW.toInstant(java.time.ZoneOffset.UTC);
        assertThatThrownBy(() -> sales.confirm(first, "WX-RET", at)).hasMessageContaining("其他轮次");
        when(returns.recordAttempt(pending, 2, "SUCCEEDED", null, NOW)).thenReturn(1);
        when(returns.complete(pending, "WX-RET", NOW)).thenReturn(2);
        when(returns.entries(ORDER)).thenReturn(List.of(pending))
                .thenReturn(List.of(refund("SUCCEEDED", NOW, "WX-RET")));
        sales.confirm(second, "WX-RET", at);
        sales.confirm(second, "WX-RET", at);
        assertThatThrownBy(() -> sales.confirm(second, "WX-OTHER", at)).hasMessageContaining("渠道凭据不同");
        assertThatThrownBy(() -> sales.confirm(second, "WX-RET", at.plusSeconds(1))).hasMessageContaining("处理时间不同");
        assertThatThrownBy(() -> sales.fail(second, "DECLINED", at)).hasMessageContaining("退款状态已改变");
        verify(returns).complete(pending, "WX-RET", NOW);
        var changes = ArgumentCaptor.forClass(TradeOrderRefunds.Progress.class);
        verify(refunds, times(2)).save(changes.capture());
        assertThat(changes.getAllValues()).containsExactly(
                new TradeOrderRefunds.Progress(ORDER, order.version(), VALUE, VALUE, ZERO, false),
                new TradeOrderRefunds.Progress(ORDER, order.version(), VALUE, ZERO, VALUE, false));
    }

    @Test
    void reconcileAcceptsTheSameCentsWithoutTrustingOtherAttemptsOrdersOrAmounts() {
        var channel = mock(RefundReconciliation.Channel.class);
        ObjectProvider<RefundReconciliation.Channel> provider = mock();
        when(provider.getIfAvailable()).thenReturn(channel);
        var callbacks = mock(SalesReturns.class);
        var job = new RefundReconciliation(provider, returns, callbacks, mock(), 10);
        var attempt = new SalesReturns.Attempt(ORDER, "TK5", "ZF4", VALUE, 2);
        when(returns.pendingRefunds(0)).thenReturn(List.of(
                new OrderReturns.Dispatch(5, ORDER, "TK5", "ZF4", VALUE, "PROCESSING", 2)));
        var at = NOW.toInstant(java.time.ZoneOffset.UTC);
        for (var invalid : List.of(
                new SalesReturns.Attempt("DD2", "TK5", "ZF4", VALUE, 2),
                new SalesReturns.Attempt(ORDER, "TK6", "ZF4", VALUE, 2),
                new SalesReturns.Attempt(ORDER, "TK5", "ZF9", VALUE, 2),
                new SalesReturns.Attempt(ORDER, "TK5", "ZF4", VALUE, 1),
                new SalesReturns.Attempt(ORDER, "TK5", "ZF4", null, 2),
                new SalesReturns.Attempt(ORDER, "TK5", "ZF4", new BigDecimal("90.001"), 2),
                new SalesReturns.Attempt(ORDER, "TK5", "ZF4", new BigDecimal("90.01"), 2))) {
            when(channel.query(attempt)).thenReturn(new RefundReconciliation.Receipt(
                    invalid, RefundReconciliation.State.SUCCEEDED, "WX-RET", at));
            job.reconcile();
        }
        verifyNoInteractions(callbacks);
        var equal = new SalesReturns.Attempt(ORDER, "TK5", "ZF4", new BigDecimal("90"), 2);
        when(channel.query(attempt)).thenReturn(new RefundReconciliation.Receipt(
                equal, RefundReconciliation.State.SUCCEEDED, "WX-RET", at));
        job.reconcile();
        verify(callbacks).confirm(attempt, "WX-RET", at);
    }

    private OrderHead inspected(OrderSettlementMode mode) {
        var order = new OrderHead(1, ORDER, "BUYER", "CLUB", "CLUB", mode, OrderWorkflowStatus.COMPLETED,
                OrderFulfillmentStatus.COMPLETED, OrderPaymentStage.RELEASED, VALUE, ZERO, VALUE, null, null, 1,
                NOW.minusDays(1), NOW.minusHours(1), NOW, null, null, null, null, null, ZERO, null, 15, null, null, 1);
        var line = saleLine();
        when(locks.lockOrder(ORDER)).thenReturn(1L);
        when(orders.find(ORDER)).thenReturn(order);
        when(orders.lines(1)).thenReturn(List.of(line));
        when(cases.heads(ORDER)).thenReturn(List.of(new AfterSaleCases.Head(2, CASE, ORDER, "BUYER", "RETURN_REFUND",
                "BUYER", "INSPECTING", "退货", null, 4, null, null, "CLUB")));
        when(cases.items(List.of(ORDER))).thenReturn(List.of(new AfterSaleCases.Item(8, CASE, ORDER, "SHIP1", "SALE",
                6, "SKU", 1L, 2, 2, 2, "DONE", "INSPECTING", "RETURN_REFUND", "BUYER", null, null, null)));
        when(cases.events(CASE)).thenReturn(List.of(new AfterSaleCases.Event(9, CASE, "WAREHOUSE_CHECK", 1L,
                null, null, null, null, 8L, 2, "QUALIFIED", null)));
        when(returns.parts(ORDER)).thenReturn(List.of(new OrderReturns.Part(7, ORDER, CASE, 6, 1, 2, VALUE)));
        return order;
    }

    private static OrderReadLine saleLine() {
        return new OrderReadLine(1, 6, "商品", "规格", 2, 2, 2, new BigDecimal("45"), VALUE, "SALE",
                "P1", "SKU", null, ZERO, null, "ZS6", "CASE", 1, VALUE, 2, "件", null, null);
    }

    private static OrderReadLine giftLine() {
        return new OrderReadLine(1, 7, "赠品", "赠品规格", 1, 1, 1, ZERO, ZERO, "GIFT",
                null, "GIFT-SKU", null, ZERO, null, null, "SINGLE", 1, ZERO, 1, "件", null, null);
    }

    private static LedgerBalance bill(LedgerStatus status, BigDecimal net, BigDecimal paid) {
        boolean collected = status == LedgerStatus.PAID;
        return new LedgerBalance(3, "AR3", ORDER, "CLUB", null, null, VALUE, net, paid, null, status, 2,
                collected ? NOW : null, collected ? "WX-1" : null, collected ? "SK1" : null,
                collected ? "WECHAT" : null, null, null, null, null, true);
    }

    private static Entry adjustment() {
        return new Entry(10, ORDER, CASE, "AR3", "REDUCE_RECEIVABLE", VALUE, "COMPLETED",
                null, null, null, null, null);
    }

    private static Entry refund(String attempt, LocalDateTime notified, String channel) {
        return new Entry(10, ORDER, CASE, "AR3", "REFUND_CASH", VALUE, "COMPLETED", "TK5", "ZF4",
                channel, "SUCCEEDED", VALUE, NOW, 2, attempt, notified, null);
    }
}
