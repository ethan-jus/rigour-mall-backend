package com.rigour.mall.usecase.finance.returns;

import static com.rigour.mall.usecase.finance.returns.ReturnSettlement.require;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.credit.api.ReturnCredits;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.finance.api.OrderReturns.Entry;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PrefixedId;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.TradeOrderRefunds;
import com.rigour.mall.usecase.finance.InvoiceEligibility;
import com.rigour.mall.usecase.finance.ledger.CreditEvidence;
import com.rigour.mall.usecase.finance.ledger.LedgerPolicy;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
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
    private final TradeOrderRefunds progress;
    private final AfterSaleCases cases;
    private final FinanceLedgers ledgers;
    private final OrderFinanceReads finance;
    private final InvoiceEligibility invoiceEligibility;
    private final OrderReturns returns;
    private final ReturnCredits credit;
    private final IdGenerator ids;

    SalesReturns(TradeOrderReads orders, TradeOrderAdministration locks, AfterSaleCases cases,
                 FinanceLedgers ledgers, OrderFinanceReads finance, OrderReturns returns,
                 ReturnCredits credit, IdGenerator ids, CreditEvidence contracts, TradeOrderRefunds progress,
                 InvoiceEligibility invoiceEligibility) {
        this.progress = progress;
        this.contracts = contracts;
        this.orders = orders;
        this.locks = locks;
        this.cases = cases;
        this.ledgers = ledgers;
        this.finance = finance;
        this.invoiceEligibility = invoiceEligibility;
        this.returns = returns;
        this.credit = credit;
        this.ids = ids;
    }

    /** 供售后、支付适配器使用。待处理时按原 TK 发起或查单，切勿根据超时重建退款。 */
    public record Instruction(String orderNo, String afterSaleNo, String refundNo, String paymentNo,
                              BigDecimal amount, String status, int attemptNo) {
        public Attempt attempt() {
            return new Attempt(orderNo, refundNo, paymentNo, amount, attemptNo);
        }
    }

    /** 轮次只用于渠道结果关联。对外幂等键始终是同一个 TK，超时必须查单。 */
    public record Attempt(String orderNo, String refundNo, String paymentNo, BigDecimal amount, int attemptNo) {}

    ReturnSettlement.Estimate quote(String no, Map<Long, Integer> selected, boolean lock) {
        var order = releasedOrder(no);
        return quote(order, orders.lines(order.id()), selected, lock);
    }

    private OrderHead releasedOrder(String no) {
        var order = orders.find(no);
        require(order != null && order.orderNo().equals(no) && order.pricingVersion() != null
                && order.paymentStage() == OrderPaymentStage.RELEASED && order.closedAt() == null,
                "无法匹配已放行的成交订单");
        return order;
    }

    private ReturnSettlement.Estimate quote(OrderHead order, List<OrderReadLine> lines,
                                             Map<Long, Integer> selected, boolean lock) {
        var no = order.orderNo();
        var history = returns.entries(no);
        var balance = checkedBalance(order, lines, lock, false, history);
        return ReturnQuote.calculate(order, lines, balance, credit.find(no, lock), history,
                returns.parts(no), selected);
    }

    private LedgerBalance checkedBalance(OrderHead order, List<OrderReadLine> lines, boolean lock,
                                         boolean allowClosed, List<Entry> history) {
        var no = order.orderNo();
        var balance = ledgers.receivableByOrder(no, lock);
        require(balance != null && no.equals(balance.orderNo()) && LedgerPolicy.matchesAmount(balance, order)
                && !returns.unresolved(no), "原单账款、到账记录或历史退款待核实");
        // 未收账期全额调减后应收已关闭，只能核对已入账记录，禁止继续申请或冲减。
        boolean fullyReduced = allowClosed && order.settlementMode() == OrderSettlementMode.CREDIT
                && balance.status() == LedgerStatus.CLOSED && balance.amount().signum() == 0;
        boolean unpaid = (balance.status() == LedgerStatus.OPEN && balance.amount().signum() > 0 || fullyReduced)
                && balance.paidAmount().signum() == 0 && balance.confirmedAt() == null;
        require(unpaid || balance.status() == LedgerStatus.PAID && ledgers.confirmed(balance.accountNo()),
                "原单账款、到账记录或历史退款待核实");
        contracts.check(order, balance, lock);
        if (order.settlementMode() == OrderSettlementMode.CASH) {
            var payments = ledgers.collectionTransactions(List.of(no), lock);
            require(balance.status() == LedgerStatus.PAID && balance.receiptNo() != null
                    && "WECHAT".equals(balance.receiptChannel()) && LedgerPolicy.cashEvidence(balance, order, payments)
                    && (payments.getFirst().verified() || payments.getFirst().originalReceipt())
                    && payments.getFirst().transactionNo().equals(balance.receiptTransactionNo()),
                    "原支付与收款记录不一致，不能申请退款");
        } else if (balance.status() == LedgerStatus.PAID) {
            // 已还账期复用开票的核销归属和支付凭据检查。未收账期仍按原应收冲减，不要求先支付。
            boolean refundStarted = history.stream().anyMatch(e -> e.refundNo() != null && !"FAILED".equals(e.refundStatus()));
            require(LedgerPolicy.creditPaymentMatches(order, balance, ledgers.collectionTransactions(List.of(no), lock),
                    refundStarted), "账期收款流水与原单核销不一致，请联系财务核对");
        }
        require(!invoiceEligibility.blocksRefund(order), "须先处理关联发票或开票申请");
        return balance;
    }

    private AfterSaleCases.Head lockedCase(String orderNo, String afterSaleNo) {
        require(locks.lockOrder(orderNo) != null, "原订单不存在");
        var head = cases.heads(orderNo).stream().filter(h -> h.no().equals(afterSaleNo)).findFirst().orElse(null);
        require(head != null && CASE.matches(head.no(), head.id()) && orderNo.equals(head.orderNo())
                && "RETURN_REFUND".equals(head.type()), "未找到对应的退货退款单");
        return head;
    }

    private OrderHead inspectedOrder(AfterSaleCases.Head head) {
        require("INSPECTING".equals(head.status()), "退货尚未验收");
        // 公共售后保存下单人和俱乐部快照。代办员工或现任负责人变化，不能改变原交易归属。
        var order = releasedOrder(head.orderNo());
        require(order.userNo() != null && order.userNo().equals(head.userNo())
                && Objects.equals(order.clubCode(), head.clubCode()), "退货主体与原订单不符");
        return order;
    }

    /** 销售结案事务内重验原始凭证，禁止用写入式清算补齐缺失记录。 */
    Entry verifyPosted(String orderNo, String afterSaleNo) {
        var head = lockedCase(orderNo, afterSaleNo);
        var order = inspectedOrder(head);
        var entries = returns.entries(orderNo);
        var entry = entries.stream().filter(e -> afterSaleNo.equals(e.afterSaleNo())).findFirst().orElse(null);
        require(entry != null && "COMPLETED".equals(entry.status()), "退货清算尚未完成");
        var lines = orders.lines(order.id());
        var inspected = inspectedQuantities(head, lines);
        var balance = checkedBalance(order, lines, true, true, entries);
        var verified = ReturnQuote.verifyPosted(order, lines, balance, credit.find(orderNo, true), entries, returns.parts(orderNo),
                afterSaleNo, inspected);
        verifyGifts(head, lines, verified, entries);
        if ("REFUND_CASH".equals(entry.kind())) {
            var payment = originalPayment(orderNo, balance);
            require(payment.number().equals(entry.paymentNo()) && order.pricingVersion().equals(payment.priceVersion())
                    && entry.refundedAt() != null && !entry.refundedAt().isBefore(payment.paidAt()),
                    "退款与原支付凭据不一致");
        } else {
            require(order.settlementMode() == OrderSettlementMode.CREDIT, "仅账期订单可冲减应收");
            credit.verifyRelease(orderNo, afterSaleNo, entry.amount());
        }
        return entry;
    }

    /** 本次退货必须逐行验收合格。重复通知只回读首次分摊，绝不再次冲减或建立退款。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Instruction settle(String orderNo, String afterSaleNo) {
        var head = lockedCase(orderNo, afterSaleNo);
        for (var e : returns.entries(orderNo)) {
            if (Objects.equals(e.afterSaleNo(), afterSaleNo)) {
                return instruction(e);
            }
        }
        var order = inspectedOrder(head);
        var lines = orders.lines(order.id());
        var selected = inspectedQuantities(head, lines);
        var quote = quote(order, lines, selected, true);
        verifyGifts(head, lines, quote, returns.entries(orderNo));
        var balance = ledgers.receivableByOrder(orderNo, true);
        boolean refund = quote.refund().signum() > 0;
        long id = ids.nextId();
        var payment = refund ? originalPayment(orderNo, balance) : null;
        var entry = new Entry(ids.nextId(), orderNo, afterSaleNo, balance.accountNo(),
                refund ? "REFUND_CASH" : "REDUCE_RECEIVABLE", quote.available(),
                refund ? "PENDING" : "COMPLETED", refund ? REFUND.format(id) : null,
                refund ? payment.number() : null, null, null, null);
        for (var line : quote.lines()) {
            if (selected.containsKey(line.itemId())) {
                require(returns.addPart(new OrderReturns.Part(ids.nextId(), orderNo, afterSaleNo, line.itemId(),
                        quote.priceVersion(), selected.get(line.itemId()), line.available())) == 1, "分摊保存失败");
            }
        }
        if (refund) {
            require(returns.reserve(id, entry) == 1 && returns.startAttempt(ids.nextId(), entry.refundNo(), 1) == 1,
                    "退款任务保存失败");
        } else {
            require(quote.release().compareTo(entry.amount()) == 0 && returns.reduce(entry, balance.version()) == 1,
                    "原账款已变更");
            credit.release(orderNo, afterSaleNo, quote.release());
        }
        require(returns.addEntry(entry) == 1, "财务处理记录保存失败");
        if (refund) saveProgress(orderNo, payment, balance);
        returns.posted(orderNo, afterSaleNo);
        return instruction(entry);
    }

    private Map<Long, Integer> inspectedQuantities(AfterSaleCases.Head head, List<OrderReadLine> lines) {
        // 同一实购行可分批退。同号赠品、验收错货和跨单行均不得进入原实购行分摊。
        record Source(String kind, long id) {}
        var skus = new HashMap<Source, String>();
        for (var line : lines) {
            require(skus.put(new Source(line.itemKind(), line.id()), line.skuCode()) == null, "原订单行重复");
        }
        // 同一事件可验收多行，同一行也可分次验收。重复的事件明细不能凑足核准件数。
        record CheckKey(long eventId, long itemId) {}
        var checked = new HashSet<CheckKey>();
        var checks = new HashMap<Long, Long>();
        for (var event : cases.events(head.no())) {
            if ("WAREHOUSE_CHECK".equals(event.stage())) {
                require(head.no().equals(event.no()) && event.itemId() != null && "QUALIFIED".equals(event.quality())
                        && event.quantity() != null && event.quantity() > 0, "验收存在差异或缺少验收记录");
                require(checked.add(new CheckKey(event.id(), event.itemId())), "存在重复验收明细");
                checks.merge(event.itemId(), event.quantity().longValue(), Math::addExact);
            }
        }
        var selected = new HashMap<Long, Integer>();
        for (var item : cases.items(List.of(head.orderNo()))) {
            if (!head.no().equals(item.no())) {
                continue;
            }
            require(head.orderNo().equals(item.orderNo()) && ("SALE".equals(item.kind()) || "GIFT".equals(item.kind()))
                    && item.skuCode() != null && item.skuCode().equals(skus.get(new Source(item.kind(), item.sourceId()))),
                    "退货商品与原订单规格不符");
            require("DONE".equals(item.progress()) && item.approved() > 0
                    && item.received() == item.approved() && item.applied() >= item.approved(), "存在未核实的退货行");
            require(Objects.equals(checks.remove(item.id()), (long) item.received()), "验收存在差异或缺少验收记录");
            if ("GIFT".equals(item.kind())) continue;
            long quantity = (long) selected.getOrDefault(item.sourceId(), 0) + item.received();
            require(quantity <= Integer.MAX_VALUE, "退货累计件数超限");
            selected.put(item.sourceId(), (int) quantity);
        }
        require(checks.isEmpty(), "存在未匹配退货行的验收记录");
        return selected;
    }

    /** 赠品只按回库件数核对。既往已入账的退货可累计，其他未清算申请、换货不作退回证明。 */
    private void verifyGifts(AfterSaleCases.Head head, List<OrderReadLine> lines, ReturnSettlement.Estimate quote,
                             List<Entry> entries) {
        var gifts = lines.stream().filter(l -> "GIFT".equals(l.itemKind())).toList();
        if (gifts.isEmpty()) return;
        var terms = new HashMap<Long, TradeOrderReads.GiftTerms>();
        for (var term : orders.giftTerms(head.orderNo())) {
            require(terms.put(term.id(), term) == null, "原赠品快照重复");
        }
        require(terms.size() == gifts.size(), "原赠品行与成交快照不符");
        var included = new HashSet<String>();
        included.add(head.no());
        for (var entry : entries) included.add(entry.afterSaleNo());
        var received = new HashMap<Long, Long>();
        for (var item : cases.items(List.of(head.orderNo()))) {
            if (!included.contains(item.no()) || !"GIFT".equals(item.kind())) continue;
            require("RETURN_REFUND".equals(item.type()) && head.orderNo().equals(item.orderNo())
                    && "DONE".equals(item.progress()) && item.received() == item.approved() && item.received() > 0
                    && gifts.stream().anyMatch(l -> l.id() == item.sourceId() && l.skuCode().equals(item.skuCode())),
                    "赠品退回凭据与原单不符");
            received.merge(item.sourceId(), (long) item.received(), Math::addExact);
        }
        for (var gift : gifts) {
            var term = terms.get(gift.id());
            long count = received.getOrDefault(gift.id(), 0L);
            require(term != null && gift.quantity() > 0 && gift.acceptedQty() == gift.quantity()
                    && gift.shippedQty() == gift.quantity() && count <= gift.quantity(), "赠品签收或退回件数待核实");
            if (term.snapshot() == null) {
                require(count == gift.quantity(), "历史活动缺少成交快照，须核实赠品全部退回");
                continue;
            }
            var rule = com.rigour.mall.usecase.trade.checkout.FrozenGiftRules.read(term.snapshot());
            require(rule != null && rule.gift() != null && rule.gift().unitMode() != null
                    && rule.gift().unitMode().name().equals(gift.saleUnit())
                    && Objects.equals(gift.packQty(), rule.gift().packQty())
                    && Objects.equals(gift.saleQuantity(), rule.gift().quantity()), "赠品成交单位与快照不符");
            var original = new ReturnGifts.Gift(head.orderNo(), term.ruleNo(), rule.version(), gift.skuCode(),
                    gift.quantity(), gift.acceptedQty(), (int) count, 0);
            require(ReturnGifts.estimate(quote, original, rule).toRecover() == 0, "未达原赠送门槛，须核实赠品退回");
        }
    }

    private static Instruction instruction(Entry e) {
        String status = "PENDING".equals(e.status()) && e.refundStatus() != null ? e.refundStatus() : e.status();
        int number = e.refundNo() == null ? 0 : e.attemptNo() == null ? 1 : e.attemptNo();
        return new Instruction(e.orderNo(), e.afterSaleNo(), e.refundNo(), e.paymentNo(), e.amount(), status, number);
    }

    /** 兼容原首轮回执，不能当作任何重试轮次的凭据。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void confirm(String orderNo, String refundNo, String paymentNo, BigDecimal amount,
                        String channelNo, Instant refundedAt) {
        confirm(new Attempt(orderNo, refundNo, paymentNo, amount, 1), channelNo, refundedAt);
    }

    /** 仅供支付服务验签成功后调用。重复结果必须与首次凭据一致。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void confirm(Attempt attempt, String channelNo, Instant refundedAt) {
        require(FinanceNumber.validExternalSerial(channelNo), "退款渠道凭据无效");
        handle(attempt, "SUCCEEDED", channelNo, null, refundedAt);
    }

    /** 已受理未出款，禁止重复发起。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void processing(Attempt attempt, Instant acceptedAt) {
        handle(attempt, "PROCESSING", null, null, acceptedAt);
    }

    /** 仅接受支付服务查证未出款的明确失败，超时或通知丢失不能走此方法。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void fail(Attempt attempt, String failureCode, Instant failedAt) {
        require(FinanceNumber.validExternalSerial(failureCode) && failureCode.length() <= 64, "退款失败凭据无效");
        handle(attempt, "FAILED", null, failureCode, failedAt);
    }

    /** 同一明确失败轮次重试一次，复用原金额、分摊和商户退款单号。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Instruction retry(Attempt failed) {
        var entry = locked(failed);
        var current = instruction(entry);
        if (current.attemptNo() == failed.attemptNo() + 1) return current;
        require(current.attemptNo() == failed.attemptNo() && "FAILED".equals(current.status())
                && "FAILED".equals(entry.attemptStatus()) && entry.notifiedAt() != null
                && FinanceNumber.validExternalSerial(entry.failureCode()), "仅已核实的失败轮次允许重试");
        var order = orders.find(entry.orderNo());
        require(order != null && !invoiceEligibility.blocksRefund(order),
                "须先处理关联发票或开票申请");
        var balance = confirmedBalance(entry);
        var payment = originalPayment(entry.orderNo(), balance);
        require(returns.changeStatus(entry, "PENDING") == 1
                && returns.startAttempt(ids.nextId(), entry.refundNo(), Math.addExact(failed.attemptNo(), 1)) == 1,
                "退款重试状态已改变");
        saveProgress(entry.orderNo(), payment, balance);
        return new Instruction(entry.orderNo(), entry.afterSaleNo(), entry.refundNo(), entry.paymentNo(),
                entry.amount(), "PENDING", failed.attemptNo() + 1);
    }

    /** 每次实际投递前短事务重验，事务外访问渠道。禁止把过期的尝试、已开票或错账送往渠道。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void verifyDispatch(Attempt attempt) {
        var entry = locked(attempt);
        require("PENDING".equals(entry.status()) && "PENDING".equals(entry.refundStatus())
                && Objects.equals(entry.attemptNo(), attempt.attemptNo())
                && entry.channelNo() == null && entry.refundedAt() == null, "当前退款已处理或轮次发生变化");
        var order = orders.find(entry.orderNo());
        require(order != null && !invoiceEligibility.blocksRefund(order), "须先处理关联发票或开票申请");
        var balance = confirmedBalance(entry);
        var payment = originalPayment(entry.orderNo(), balance);
        require(payment.number().equals(attempt.paymentNo()), "发起退款的支付凭据已变更");
        progressFact(entry.orderNo(), payment, balance);
    }

    private Entry locked(Attempt attempt) {
        require(attempt != null && attempt.attemptNo() > 0 && REFUND.parse(attempt.refundNo()).isPresent()
                && PAYMENT.parse(attempt.paymentNo()).isPresent() && locks.lockOrder(attempt.orderNo()) != null,
                "退款凭据无效");
        var entry = returns.entries(attempt.orderNo()).stream()
                .filter(e -> attempt.refundNo().equals(e.refundNo())).findFirst().orElse(null);
        require(entry != null && attempt.orderNo().equals(entry.orderNo()) && attempt.paymentNo().equals(entry.paymentNo())
                && ("REFUND_CASH".equals(entry.kind()) || "CANCEL_REFUND".equals(entry.kind()))
                && entry.amount().signum() > 0 && entry.amount().compareTo(ReturnSettlement.money(attempt.amount())) == 0
                && entry.refundAmount() != null && entry.refundAmount().compareTo(attempt.amount()) == 0
                && (entry.attemptNo() == null || Objects.equals(entry.refundStatus(), entry.attemptStatus())),
                "原退款与回执不符");
        return entry;
    }

    private LedgerBalance confirmedBalance(Entry entry) {
        var balance = ledgers.receivableByOrder(entry.orderNo(), true);
        require(balance != null && balance.accountNo().equals(entry.receivableNo())
                && ledgers.confirmed(balance.accountNo()) && !returns.unresolved(entry.orderNo()), "原收款已变更");
        return balance;
    }

    private void handle(Attempt attempt, String status, String channelNo, String code, Instant at) {
        var entry = locked(attempt);
        require(at != null && instruction(entry).attemptNo() == attempt.attemptNo(), "退款回执轮次或时间不符");
        var time = LocalDateTime.ofInstant(at, ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        boolean success = "SUCCEEDED".equals(status);
        if (status.equals(entry.refundStatus())) {
            require(success ? "COMPLETED".equals(entry.status()) && channelNo.equals(entry.channelNo())
                            && time.equals(entry.refundedAt())
                        : "PENDING".equals(entry.status()) && time.equals(entry.notifiedAt())
                            && Objects.equals(code, entry.failureCode()), "同一退款回执不一致");
            return;
        }
        require("PENDING".equals(entry.status()) && ("PENDING".equals(entry.refundStatus())
                || "PROCESSING".equals(entry.refundStatus())), "退款状态已改变");
        var balance = confirmedBalance(entry);
        var payment = originalPayment(entry.orderNo(), balance);
        require(attempt.paymentNo().equals(payment.number()) && !time.isBefore(payment.paidAt()),
                "原付款已变更或退款时间早于付款");
        // 旧待处理任务仅在收到第一轮真实结果时补记，不回填历史已完成单。
        if (entry.attemptNo() == null) {
            require(returns.startAttempt(ids.nextId(), entry.refundNo(), 1) == 1, "原退款任务状态已改变");
        }
        require(returns.recordAttempt(entry, attempt.attemptNo(), status, code, time) == 1, "退款回执时间或轮次不符");
        require(success ? returns.complete(entry, channelNo, time) == 2 : returns.changeStatus(entry, status) == 1,
                "退款状态已改变");
        saveProgress(entry.orderNo(), payment, balance);
    }

    /** 未发货现金单必须已由唯一原支付核销。详情只读预判，撤销事务内按订单、应收、流水顺序重新加锁。 */
    public boolean canCancelPaid(OrderHead order, boolean lock) {
        if (order.workflowStatus() != OrderWorkflowStatus.TO_SHIP || order.settlementMode() != OrderSettlementMode.CASH
                || order.closedAt() != null || order.completedAt() != null || order.paidAt() == null) return false;
        var no = order.orderNo();
        var bill = ledgers.receivableByOrder(no, lock);
        if (bill == null || bill.status() != LedgerStatus.PAID || bill.paidAmount().compareTo(order.payableAmount()) != 0
                || !ledgers.confirmed(bill.accountNo()) || invoiceEligibility.blocksRefund(order)
                || !cases.heads(no).isEmpty() || !returns.entries(no).isEmpty() || returns.unresolved(no)
                || !finance.refunds(no).isEmpty()) return false;
        var transactions = ledgers.collectionTransactions(List.of(no), lock);
        return LedgerPolicy.cashMatched(bill, order, transactions)
                && transactions.getFirst().transactionNo().equals(bill.receiptTransactionNo());
    }

    /** 调用方已持有原订单锁、确认仓储停发并登记本人撤销，任一步失败均随外层事务回滚。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Instruction refundCancellation(String no) {
        var order = orders.find(no);
        require(order != null && no.equals(order.orderNo()) && order.workflowStatus() == OrderWorkflowStatus.CANCELLED
                && order.settlementMode() == OrderSettlementMode.CASH && order.paidAt() != null
                && order.closedAt() != null && order.completedAt() == null && returns.entries(no).isEmpty()
                && !invoiceEligibility.blocksRefund(order) && cases.heads(no).isEmpty()
                && !returns.unresolved(no) && finance.refunds(no).isEmpty(), "当前订单不允许重复撤销或退款");
        var balance = ledgers.receivableByOrder(no, true);
        require(balance != null && balance.status() == LedgerStatus.PAID && ledgers.confirmed(balance.accountNo())
                && balance.paidAmount().compareTo(order.payableAmount()) == 0, "原收款已变更");
        var payment = originalPayment(no, balance);
        long id = ids.nextId();
        var entry = new Entry(ids.nextId(), no, null, balance.accountNo(), "CANCEL_REFUND", payment.amount(),
                "PENDING", REFUND.format(id), payment.number(), null, null, null);
        require(returns.reserve(id, entry) == 1 && returns.startAttempt(ids.nextId(), entry.refundNo(), 1) == 1
                && returns.addEntry(entry) == 1, "撤单退款任务保存失败");
        saveProgress(no, payment, balance);
        return instruction(entry);
    }

    private OrderReturns.Payment originalPayment(String orderNo, LedgerBalance balance) {
        var payments = returns.payments(orderNo);
        require("WECHAT".equals(balance.receiptChannel()) && payments.size() == 1,
                "原路退款需要唯一的微信实付凭据，线下收款请交财务复核");
        var p = payments.getFirst();
        require(PAYMENT.matches(p.number(), p.id()) && FinanceNumber.validExternalSerial(p.channelNo())
                && p.channelNo().equals(balance.receiptTransactionNo()) && p.amount().compareTo(balance.paidAmount()) == 0,
                "支付流水或实收金额不符");
        return p;
    }

    /** 在同一订单锁内按售后调整与退款流水重新汇总。冲减应收不出款，异常关联不推进订单。 */
    private void saveProgress(String orderNo, OrderReturns.Payment payment, LedgerBalance balance) {
        require(progress.save(progressFact(orderNo, payment, balance)) == 1, "原订单退款进度已变更");
    }

    private TradeOrderRefunds.Progress progressFact(String orderNo, OrderReturns.Payment payment, LedgerBalance balance) {
        var order = orders.find(orderNo);
        require(order != null && orderNo.equals(order.orderNo()) && order.pricingVersion() != null
                && order.pricingVersion().equals(payment.priceVersion()) && LedgerPolicy.matchesAmount(balance, order),
                "原订单、成交版本或应收已变更");
        var entries = returns.entries(orderNo);
        boolean cancellation = order.workflowStatus() == OrderWorkflowStatus.CANCELLED;
        require(cancellation ? order.settlementMode() == OrderSettlementMode.CASH && order.paidAt() != null
                    && order.closedAt() != null && entries.size() == 1 && entries.getFirst().afterSaleNo() == null
                    && entries.getFirst().amount().compareTo(payment.amount()) == 0
                    && order.payableAmount().compareTo(payment.amount()) == 0
                : order.paymentStage() == OrderPaymentStage.RELEASED && order.closedAt() == null,
                "原订单不允许此退款");
        BigDecimal pending = BigDecimal.ZERO;
        BigDecimal succeeded = BigDecimal.ZERO;
        BigDecimal failed = BigDecimal.ZERO;
        var numbers = new HashSet<String>();
        for (var entry : entries) {
            if ("REDUCE_RECEIVABLE".equals(entry.kind()) && entry.refundNo() == null) continue;
            require((cancellation ? "CANCEL_REFUND" : "REFUND_CASH").equals(entry.kind())
                    && balance.accountNo().equals(entry.receivableNo())
                    && (entry.attemptNo() == null || Objects.equals(entry.refundStatus(), entry.attemptStatus()))
                    && REFUND.parse(entry.refundNo()).isPresent() && numbers.add(entry.refundNo())
                    && payment.number().equals(entry.paymentNo()) && entry.amount().signum() > 0
                    && entry.refundAmount() != null && entry.amount().compareTo(entry.refundAmount()) == 0,
                    "退款流水与原订单不符");
            if ("COMPLETED".equals(entry.status())) {
                require("SUCCEEDED".equals(entry.refundStatus()) && entry.refundedAt() != null
                        && FinanceNumber.validExternalSerial(entry.channelNo()), "退款记录状态或渠道凭据不符");
                succeeded = succeeded.add(entry.amount());
                continue;
            }
            require("PENDING".equals(entry.status()) && entry.channelNo() == null && entry.refundedAt() == null,
                    "未完成退款的状态或凭据不符");
            if ("FAILED".equals(entry.refundStatus())) {
                require("FAILED".equals(entry.attemptStatus()) && entry.notifiedAt() != null, "退款失败依据缺失");
                failed = failed.add(entry.amount());
            } else {
                require("PENDING".equals(entry.refundStatus()) || "PROCESSING".equals(entry.refundStatus()),
                        "退款处理状态不符");
                pending = pending.add(entry.amount());
            }
        }
        require(pending.add(succeeded).add(failed).compareTo(balance.paidAmount()) <= 0, "累计退款超过原实收");
        return new TradeOrderRefunds.Progress(orderNo, order.version(), balance.paidAmount(),
                pending, succeeded, failed.signum() > 0);
    }
}
