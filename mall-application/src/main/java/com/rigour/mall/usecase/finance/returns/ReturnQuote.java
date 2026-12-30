package com.rigour.mall.usecase.finance.returns;

import static com.rigour.mall.usecase.finance.returns.ReturnSettlement.require;
import static java.math.BigDecimal.ZERO;

import com.rigour.mall.credit.api.ReturnCredits;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.OrderReturns.Entry;
import com.rigour.mall.finance.api.OrderReturns.Part;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.usecase.finance.returns.ReturnSettlement.Processed;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 用财务主单和分摊行分别重建累计额。拒绝历史缺行、错版本或跨单，绝不按实时活动重新折价。 */
final class ReturnQuote {
    private ReturnQuote() {}

    static ReturnSettlement.Estimate calculate(OrderHead order, List<OrderReadLine> lines, LedgerBalance balance,
            boolean receivableOnly, ReturnCredits.Hold hold, List<Entry> entries, List<Part> parts, Map<Long, Integer> selected) {
        require(!selected.isEmpty(), FinanceError.RETURN_ITEM_NOT_FOUND);
        var result = reconcile(order, lines, balance, receivableOnly, hold, entries, parts, selected);
        require(!result.partialReceipt() && result.available().signum() > 0, FinanceError.RETURN_AMOUNT_UNAVAILABLE);
        return result;
    }

    /** 结案只对账，已入账件数不能再作为新申请叠加。历史分摊必须覆盖本次实收及原单全部调减。 */
    static void verifyPosted(OrderHead order, List<OrderReadLine> lines, LedgerBalance balance,
            boolean receivableOnly, ReturnCredits.Hold hold, List<Entry> entries, List<Part> parts, String afterSaleNo,
            Map<Long, Integer> inspected) {
        var remaining = new HashMap<>(inspected);
        for (var part : parts) {
            if (afterSaleNo.equals(part.afterSaleNo())) {
                require(remaining.remove(part.itemId(), part.quantity()), FinanceError.RETURN_RECEIVED_MISMATCH);
            }
        }
        require(!inspected.isEmpty() && remaining.isEmpty(), FinanceError.RETURN_ALLOCATION_MISSING);
        var result = reconcile(order, lines, balance, receivableOnly, hold, entries, parts, Map.of());
        require(!result.partialReceipt() && result.available().signum() == 0, FinanceError.RETURN_ALLOCATION_MISMATCH);
    }

    static ReturnSettlement.Estimate reconcile(OrderHead order, List<OrderReadLine> lines, LedgerBalance balance,
            boolean receivableOnly, ReturnCredits.Hold hold, List<Entry> entries, List<Part> parts, Map<Long, Integer> selected) {
        var history = new HashMap<String, Entry>();
        var totals = new HashMap<String, BigDecimal>();
        var quantities = new HashMap<Long, Integer>();
        var amounts = new HashMap<Long, Processed>();
        var processed = Processed.NONE;
        for (var e : entries) {
            require(e.receivableNo().equals(balance.accountNo()) && e.orderNo().equals(order.orderNo())
                    && history.put(e.afterSaleNo(), e) == null && e.amount().signum() > 0, FinanceError.RETURN_ACCOUNT_MISMATCH);
            processed = processed.plus(posting(e, e.amount()));
        }
        for (var p : parts) {
            var e = history.get(p.afterSaleNo());
            require(e != null && order.orderNo().equals(p.orderNo()) && order.pricingVersion() == p.priceVersion()
                    && p.quantity() > 0 && p.amount().signum() >= 0, FinanceError.RETURN_ALLOCATION_ORDER_MISMATCH);
            totals.merge(p.afterSaleNo(), p.amount(), BigDecimal::add);
            quantities.merge(p.itemId(), p.quantity(), Math::addExact);
            amounts.merge(p.itemId(), posting(e, p.amount()), Processed::plus);
        }
        for (var e : entries) {
            require(e.amount().compareTo(totals.getOrDefault(e.afterSaleNo(), ZERO)) == 0, FinanceError.RETURN_HISTORY_MISMATCH);
        }
        require(balance.amount().add(processed.adjusted()).compareTo(order.payableAmount()) == 0,
                FinanceError.RETURN_NET_MISMATCH);
        require((order.settlementMode() == OrderSettlementMode.CASH && hold == null)
                || (order.settlementMode() == OrderSettlementMode.CREDIT && order.clubCode() != null
                    && (receivableOnly ? hold == null : hold != null && Objects.equals(hold.clubCode(), order.clubCode()))
                    && Objects.equals(balance.clubCode(), order.clubCode())), FinanceError.RETURN_CREDIT_OWNER_MISMATCH);
        var credit = hold == null ? ReturnSettlement.Credit.NONE
                : new ReturnSettlement.Credit(true, hold.reserved(), hold.released());
        var source = new ReturnSettlement.Order(order.orderNo(), order.pricingVersion(), order.settlementMode(),
                order.payableAmount(), balance.paidAmount(), processed, credit);
        var remaining = new HashMap<>(selected);
        var goods = new ArrayList<ReturnSettlement.Line>();
        for (var line : lines) {
            if ("GIFT".equals(line.itemKind())) continue;
            require("SALE".equals(line.itemKind()) && line.orderId() == order.id() && line.saleQuantity() != null
                    && line.saleQuantity() > 0 && line.subtotal() != null && line.lineDiscountAmount() != null,
                    FinanceError.RETURN_SNAPSHOT_MISSING);
            int prior = quantities.getOrDefault(line.id(), 0);
            int now = remaining.getOrDefault(line.id(), 0);
            require(now >= 0 && (long) prior + now <= line.acceptedQty(), FinanceError.RETURN_QUANTITY_EXCEEDED);
            var previous = amounts.getOrDefault(line.id(), Processed.NONE);
            var sale = new ReturnSettlement.Line(order.orderNo(), line.id(), order.pricingVersion(), line.skuCode(),
                    line.saleQuantity(), line.quantity() / line.saleQuantity(), line.quantity(),
                    line.subtotal().add(line.lineDiscountAmount()), line.subtotal(), prior + now, previous);
            require(line.quantity() > 0 && ReturnSettlement.allocated(line.subtotal(), sale, prior)
                    .compareTo(previous.total()) == 0, FinanceError.RETURN_HISTORY_QUANTITY_MISMATCH);
            goods.add(sale);
            remaining.remove(line.id());
            quantities.remove(line.id());
        }
        require(remaining.isEmpty() && quantities.isEmpty(), FinanceError.RETURN_ITEM_NOT_FOUND);
        var result = ReturnSettlement.estimate(source, goods,
                new ReturnSettlement.Freight(order.freightAmount(), ZERO, Processed.NONE));
        require(result.original().gross().compareTo(ReturnSettlement.money(order.goodsAmount())) == 0
                && order.goodsAmount().subtract(ReturnSettlement.money(order.discountAmount()))
                    .add(order.freightAmount()).compareTo(order.payableAmount()) == 0, FinanceError.RETURN_DISCOUNT_MISMATCH);
        return result;
    }

    private static Processed posting(Entry e, BigDecimal amount) {
        boolean done = "COMPLETED".equals(e.status());
        if ("REDUCE_RECEIVABLE".equals(e.kind())) {
            require(done && e.refundNo() == null, FinanceError.RETURN_ADJUSTMENT_PENDING);
            return new Processed(amount, ZERO, ZERO, ZERO);
        }
        require("REFUND_CASH".equals(e.kind()) && e.refundNo() != null && e.refundAmount() != null
                && e.amount().compareTo(e.refundAmount()) == 0
                && (done && "SUCCEEDED".equals(e.refundStatus())
                    || "PENDING".equals(e.status()) && ("PENDING".equals(e.refundStatus())
                        || "PROCESSING".equals(e.refundStatus()) || "FAILED".equals(e.refundStatus()))),
                FinanceError.RETURN_REFUND_MISMATCH);
        // 失败未出款，但原分摊仍锁定给同一 TK 重试，不能再分配给另一张售后单。
        return done ? new Processed(ZERO, amount, ZERO, ZERO) : new Processed(ZERO, ZERO, ZERO, amount);
    }
}
