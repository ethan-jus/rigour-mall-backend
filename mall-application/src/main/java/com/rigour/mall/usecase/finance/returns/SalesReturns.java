package com.rigour.mall.usecase.finance.returns;

import static com.rigour.mall.usecase.finance.returns.ReturnSettlement.require;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.credit.api.ReturnCredits;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.finance.api.OrderReturns.Entry;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PrefixedId;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CreditEvidence;
import com.rigour.mall.usecase.finance.ledger.LedgerPolicy;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 商城退货清算。仅供公共售后在验收后调用，会员、管理端都不能直接发起资金划转。 */
@Service
public class SalesReturns {
    private static final PrefixedId REFUND = new PrefixedId("TK");
    private static final PrefixedId PAYMENT = new PrefixedId("ZF");
    private static final PrefixedId CASE = new PrefixedId("SH");
    private final CreditEvidence contracts;
    private final TradeOrderReads orders;
    private final TradeOrderAdministration locks;
    private final AfterSaleCases cases;
    private final FinanceLedgers ledgers;
    private final OrderFinanceReads finance;
    private final OrderReturns returns;
    private final ReturnCredits credit;
    private final IdGenerator ids;

    SalesReturns(TradeOrderReads orders, TradeOrderAdministration locks, AfterSaleCases cases,
                 FinanceLedgers ledgers, OrderFinanceReads finance, OrderReturns returns,
                 ReturnCredits credit, IdGenerator ids, CreditEvidence contracts) {
        this.contracts = contracts;
        this.orders = orders;
        this.locks = locks;
        this.cases = cases;
        this.ledgers = ledgers;
        this.finance = finance;
        this.returns = returns;
        this.credit = credit;
        this.ids = ids;
    }

    /** 供售后、支付适配器使用。待处理时按原 TK 发起或查单，切勿根据超时重建退款。 */
    public record Instruction(String orderNo, String afterSaleNo, String refundNo, String paymentNo,
                              BigDecimal amount, String status) {}

    ReturnSettlement.Estimate quote(String no, Map<Long, Integer> selected, boolean lock) {
        var order = orders.find(no);
        require(order != null && order.orderNo().equals(no) && order.pricingVersion() != null
                && order.paymentStage() == OrderPaymentStage.RELEASED && order.closedAt() == null,
                "无法匹配已放行的成交订单");
        var balance = ledgers.receivableByOrder(no, lock);
        require(balance != null && no.equals(balance.orderNo()) && LedgerPolicy.matchesAmount(balance, order)
                && !returns.unresolved(no)
                && (balance.status() == LedgerStatus.OPEN && balance.paidAmount().signum() == 0 && balance.confirmedAt() == null
                || balance.status() == LedgerStatus.PAID && ledgers.confirmed(balance.accountNo())),
                "原单账款、到账记录或历史退款待核实");
        contracts.check(order, balance, lock);
        if (order.settlementMode() == OrderSettlementMode.CASH) {
            var payments = ledgers.collectionTransactions(List.of(no), lock);
            require(balance.status() == LedgerStatus.PAID && balance.receiptNo() != null
                    && LedgerPolicy.cashEvidence(balance, order, payments)
                    && (payments.getFirst().verified() || payments.getFirst().originalReceipt())
                    && payments.getFirst().transactionNo().equals(balance.receiptTransactionNo()),
                    "原支付与收款记录不一致，不能申请退款");
        }
        var lines = orders.lines(order.id());
        if (lock) {
            require(lines.stream().noneMatch(line -> "GIFT".equals(line.itemKind())), "含赠品订单须先复核赠品退回或豁免");
            require(finance.invoices(Map.of(order.id(), no)).isEmpty(), "须先处理关联发票或开票申请");
        }
        return ReturnQuote.calculate(order, lines, balance, credit.find(no, lock), returns.entries(no),
                returns.parts(no), selected);
    }

    /** 本次退货必须逐行验收合格。重复通知只回读首次分摊，绝不再次冲减或建立退款。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Instruction settle(String orderNo, String afterSaleNo) {
        require(locks.lockOrder(orderNo) != null, "原订单不存在");
        var head = cases.heads(orderNo).stream().filter(h -> h.no().equals(afterSaleNo)).findFirst().orElse(null);
        require(head != null && CASE.matches(head.no(), head.id()) && orderNo.equals(head.orderNo())
                && "RETURN_REFUND".equals(head.type()), "未找到对应的退货退款单");
        for (var e : returns.entries(orderNo)) {
            if (e.afterSaleNo().equals(afterSaleNo)) return instruction(e);
        }
        require("INSPECTING".equals(head.status()), "退货尚未验收");
        var selected = new HashMap<Long, Integer>();
        var events = cases.events(afterSaleNo);
        for (var item : cases.items(List.of(orderNo))) {
            if (!afterSaleNo.equals(item.no())) continue;
            require("SALE".equals(item.kind()) && "DONE".equals(item.progress()) && item.approved() > 0
                    && item.received() == item.approved() && item.applied() >= item.approved(), "存在未核实的退货行");
            var checks = events.stream().filter(e -> "WAREHOUSE_CHECK".equals(e.stage())
                    && Objects.equals(e.itemId(), item.id())).toList();
            require(checks.stream().allMatch(e -> "QUALIFIED".equals(e.quality()) && e.quantity() != null
                    && e.quantity() > 0) && checks.stream().mapToLong(AfterSaleCases.Event::quantity).sum()
                    == item.received(), "验收存在差异或缺少验收记录");
            selected.merge(item.sourceId(), item.received(), Math::addExact);
        }
        var quote = quote(orderNo, selected, true);
        var balance = ledgers.receivableByOrder(orderNo, true);
        boolean refund = quote.refund().signum() > 0;
        long id = ids.nextId();
        String paymentNo = null;
        if (refund) {
            var payments = returns.payments(orderNo);
            require(payments.size() == 1, "原路退款需要唯一的微信实付凭据，线下收款请交财务复核");
            var p = payments.getFirst();
            require(PAYMENT.matches(p.number(), p.id()) && FinanceNumber.validExternalSerial(p.channelNo())
                    && p.channelNo().equals(balance.receiptTransactionNo()) && p.amount().compareTo(balance.paidAmount()) == 0
                    && Objects.equals(p.priceVersion(), quote.priceVersion()), "支付流水、实收金额或成交版本不符");
            paymentNo = p.number();
        }
        var entry = new Entry(ids.nextId(), orderNo, afterSaleNo, balance.accountNo(),
                refund ? "REFUND_CASH" : "REDUCE_RECEIVABLE", quote.available(),
                refund ? "PENDING" : "COMPLETED", refund ? REFUND.format(id) : null, paymentNo, null, null, null);
        for (var line : quote.lines()) {
            if (selected.containsKey(line.itemId())) {
                require(returns.addPart(new OrderReturns.Part(ids.nextId(), orderNo, afterSaleNo, line.itemId(),
                        quote.priceVersion(), selected.get(line.itemId()), line.available())) == 1, "分摊保存失败");
            }
        }
        if (refund) {
            require(returns.reserve(id, entry) == 1, "退款任务保存失败");
        } else {
            require(quote.release().compareTo(entry.amount()) == 0 && returns.reduce(entry, balance.version()) == 1,
                    "原账款已变更");
            credit.release(orderNo, afterSaleNo, quote.release());
        }
        require(returns.addEntry(entry) == 1, "财务处理记录保存失败");
        return instruction(entry);
    }

    private static Instruction instruction(Entry e) {
        return new Instruction(e.orderNo(), e.afterSaleNo(), e.refundNo(), e.paymentNo(), e.amount(), e.status());
    }

    /** 仅供支付服务验签且确认成功后回写。无公开回调入口，重复结果必须与首次凭据一致。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void confirm(String orderNo, String refundNo, String paymentNo, BigDecimal amount,
                        String channelNo, Instant refundedAt) {
        require(REFUND.parse(refundNo).isPresent() && PAYMENT.parse(paymentNo).isPresent()
                && FinanceNumber.validExternalSerial(channelNo) && refundedAt != null
                && locks.lockOrder(orderNo) != null, "退款凭据无效");
        var result = returns.entries(orderNo).stream().filter(e -> refundNo.equals(e.refundNo())).findFirst().orElse(null);
        require(result != null && paymentNo.equals(result.paymentNo()) && "REFUND_CASH".equals(result.kind())
                && result.amount().compareTo(ReturnSettlement.money(amount)) == 0
                && result.refundAmount() != null && result.refundAmount().compareTo(amount) == 0, "原退款与回执不符");
        if ("COMPLETED".equals(result.status())) {
            require("SUCCEEDED".equals(result.refundStatus()) && channelNo.equals(result.channelNo()), "同一退款回执不一致");
            return;
        }
        var paid = returns.payments(orderNo);
        var time = LocalDateTime.ofInstant(refundedAt, ZoneOffset.UTC);
        require(paid.size() == 1 && paymentNo.equals(paid.getFirst().number())
                && PAYMENT.matches(paymentNo, paid.getFirst().id()) && !time.isBefore(paid.getFirst().paidAt())
                && paid.getFirst().amount().compareTo(amount) >= 0, "原付款已变更或退款时间早于付款");
        require("PENDING".equals(result.status()) && "PENDING".equals(result.refundStatus())
                && returns.complete(result, channelNo, time) == 2,
                "退款状态已改变");
    }
}
