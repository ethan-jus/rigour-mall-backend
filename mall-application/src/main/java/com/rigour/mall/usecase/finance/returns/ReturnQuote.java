package com.rigour.mall.usecase.finance.returns;

import static com.rigour.mall.usecase.finance.returns.ReturnSettlement.require;
import static java.math.BigDecimal.ZERO;

import com.rigour.mall.credit.api.ReturnCredits;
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
            ReturnCredits.Hold hold, List<Entry> entries, List<Part> parts, Map<Long, Integer> selected) {
        require(!selected.isEmpty(), "未匹配原实购行");
        var result = reconcile(order, lines, balance, hold, entries, parts, selected);
        require(!result.partialReceipt() && result.available().signum() > 0, "历史部分收款或申请金额为零");
        return result;
    }

    /** 结案只对账，已入账件数不能再作为新申请叠加。历史分摊必须覆盖本次实收及原单全部调减。 */
    static ReturnSettlement.Estimate verifyPosted(OrderHead order, List<OrderReadLine> lines, LedgerBalance balance,
            ReturnCredits.Hold hold, List<Entry> entries, List<Part> parts, String afterSaleNo,
            Map<Long, Integer> inspected) {
        var remaining = new HashMap<>(inspected);
        for (var part : parts) {
            if (afterSaleNo.equals(part.afterSaleNo())) {
                require(remaining.remove(part.itemId(), part.quantity()), "退货分摊与本次实收不一致");
            }
        }
        require(!inspected.isEmpty() && remaining.isEmpty(), "本次验收明细缺少退货分摊");
        var result = reconcile(order, lines, balance, hold, entries, parts, Map.of());
        require(!result.partialReceipt() && result.available().signum() == 0, "退货实际分摊与应处理金额不符");
        return result;
    }

    private static ReturnSettlement.Estimate reconcile(OrderHead order, List<OrderReadLine> lines, LedgerBalance balance,
            ReturnCredits.Hold hold, List<Entry> entries, List<Part> parts, Map<Long, Integer> selected) {
        var history = new HashMap<String, Entry>();
        var totals = new HashMap<String, BigDecimal>();
        var quantities = new HashMap<Long, Integer>();
        var amounts = new HashMap<Long, Processed>();
        var processed = Processed.NONE;
        for (var e : entries) {
            require(e.receivableNo().equals(balance.accountNo()) && e.orderNo().equals(order.orderNo())
                    && history.put(e.afterSaleNo(), e) == null && e.amount().signum() > 0, "历史调整与原应收不符");
            processed = processed.plus(posting(e, e.amount()));
        }
        for (var p : parts) {
            var e = history.get(p.afterSaleNo());
            require(e != null && order.orderNo().equals(p.orderNo()) && order.pricingVersion() == p.priceVersion()
                    && p.quantity() > 0 && p.amount().signum() >= 0, "退货分摊明细与原单不符");
            totals.merge(p.afterSaleNo(), p.amount(), BigDecimal::add);
            quantities.merge(p.itemId(), p.quantity(), Math::addExact);
            amounts.merge(p.itemId(), posting(e, p.amount()), Processed::plus);
        }
        for (var e : entries) {
            require(e.amount().compareTo(totals.getOrDefault(e.afterSaleNo(), ZERO)) == 0, "历史退货分摊与财务调整不符");
        }
        require(balance.amount().add(processed.adjusted()).compareTo(order.payableAmount()) == 0,
                "当前应收与原单及售后调整不符");
        require((order.settlementMode() == OrderSettlementMode.CASH && hold == null)
                || (order.settlementMode() == OrderSettlementMode.CREDIT && hold != null
                    && order.clubCode() != null && Objects.equals(hold.clubCode(), order.clubCode())
                    && Objects.equals(balance.clubCode(), order.clubCode())), "原单与授信主体不符");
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
                    "成交商品快照缺失");
            int prior = quantities.getOrDefault(line.id(), 0);
            int now = remaining.getOrDefault(line.id(), 0);
            require(now >= 0 && (long) prior + now <= line.acceptedQty(), "退货数量超过商品实签件数");
            var previous = amounts.getOrDefault(line.id(), Processed.NONE);
            var sale = new ReturnSettlement.Line(order.orderNo(), line.id(), order.pricingVersion(), line.skuCode(),
                    line.saleQuantity(), line.quantity() / line.saleQuantity(), line.quantity(),
                    line.subtotal().add(line.lineDiscountAmount()), line.subtotal(), prior + now, previous);
            require(line.quantity() > 0 && ReturnSettlement.allocated(line.subtotal(), sale, prior)
                    .compareTo(previous.total()) == 0, "历史退货件数与已分摊金额不符");
            goods.add(sale);
            remaining.remove(line.id());
            quantities.remove(line.id());
        }
        require(remaining.isEmpty() && quantities.isEmpty(), "未匹配原实购行");
        var result = ReturnSettlement.estimate(source, goods,
                new ReturnSettlement.Freight(order.freightAmount(), ZERO, Processed.NONE));
        require(result.original().gross().compareTo(ReturnSettlement.money(order.goodsAmount())) == 0
                && order.goodsAmount().subtract(ReturnSettlement.money(order.discountAmount()))
                    .add(order.freightAmount()).compareTo(order.payableAmount()) == 0, "订单折扣与商品分摊金额不符");
        return result;
    }

    private static Processed posting(Entry e, BigDecimal amount) {
        boolean done = "COMPLETED".equals(e.status());
        if ("REDUCE_RECEIVABLE".equals(e.kind())) {
            require(done && e.refundNo() == null, "存在未完成的应收调整");
            return new Processed(amount, ZERO, ZERO, ZERO);
        }
        require("REFUND_CASH".equals(e.kind()) && e.refundNo() != null && e.refundAmount() != null
                && e.amount().compareTo(e.refundAmount()) == 0
                && (done && "SUCCEEDED".equals(e.refundStatus())
                    || "PENDING".equals(e.status()) && ("PENDING".equals(e.refundStatus())
                        || "PROCESSING".equals(e.refundStatus()) || "FAILED".equals(e.refundStatus()))),
                "退款记录状态或金额不符");
        // 失败未出款，但原分摊仍锁定给同一 TK 重试，不能再分配给另一张售后单。
        return done ? new Processed(ZERO, amount, ZERO, ZERO) : new Processed(ZERO, ZERO, ZERO, amount);
    }
}
