package com.rigour.mall.usecase.finance.returns;

import static com.rigour.mall.usecase.finance.returns.ReturnSettlement.require;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.credit.api.ReturnCredits;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.finance.api.OrderReturns.Entry;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.foundation.BizException;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 商城退货清算。仅供公共售后在验收后调用，会员、管理端都不能直接发起资金划转。 */
@Service
public class SalesReturns {
    private static final Logger LOG = LoggerFactory.getLogger(SalesReturns.class);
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
                FinanceError.REFUND_ORDER_UNAVAILABLE);
        return order;
    }

    private ReturnSettlement.Estimate quote(OrderHead order, List<OrderReadLine> lines,
                                             Map<Long, Integer> selected, boolean lock) {
        var no = order.orderNo();
        var history = returns.entries(no);
        var checked = checkedBalance(order, lock, false, history);
        return ReturnQuote.calculate(order, lines, checked.bill(), checked.receivableOnly(), credit.find(no, lock), history,
                returns.parts(no), selected);
    }

    private record CheckedBalance(LedgerBalance bill, boolean receivableOnly) {}

    private CheckedBalance checkedBalance(OrderHead order, boolean lock, boolean allowClosed, List<Entry> history) {
        var no = order.orderNo();
        var balance = ledgers.receivableByOrder(no, lock);
        require(balance != null && no.equals(balance.orderNo()) && LedgerPolicy.matchesAmount(balance, order),
                FinanceError.REFUND_LEDGER_UNVERIFIED);
        require(!returns.unresolved(no), FinanceError.REFUND_HISTORY_UNRESOLVED);
        // 未收账期全额调减后应收已关闭，只能核对已入账记录，禁止继续申请或冲减。
        boolean fullyReduced = allowClosed && order.settlementMode() == OrderSettlementMode.CREDIT
                && balance.status() == LedgerStatus.CLOSED && balance.amount().signum() == 0;
        boolean unpaid = (balance.status() == LedgerStatus.OPEN && balance.amount().signum() > 0 || fullyReduced)
                && balance.paidAmount().signum() == 0 && balance.confirmedAt() == null;
        require(unpaid || balance.status() == LedgerStatus.PAID && ledgers.confirmed(balance.accountNo()),
                FinanceError.REFUND_RECEIPT_UNVERIFIED);
        boolean receivableOnly = contracts.check(order, balance, lock);
        if (order.settlementMode() == OrderSettlementMode.CASH) {
            var payments = ledgers.collectionTransactions(List.of(no), lock);
            require(balance.status() == LedgerStatus.PAID && balance.receiptNo() != null
                    && "WECHAT".equals(balance.receiptChannel()) && LedgerPolicy.cashEvidence(balance, order, payments)
                    && (payments.getFirst().verified() || payments.getFirst().originalReceipt())
                    && payments.getFirst().transactionNo().equals(balance.receiptTransactionNo()),
                    FinanceError.REFUND_PAYMENT_MISMATCH);
        } else if (balance.status() == LedgerStatus.PAID) {
            // 已还账期复用开票的核销归属和支付凭据检查。未收账期仍按原应收冲减，不要求先支付。
            boolean refundStarted = history.stream().anyMatch(e -> e.refundNo() != null && !"FAILED".equals(e.refundStatus()));
            require(LedgerPolicy.creditPaymentMatches(order, balance, ledgers.collectionTransactions(List.of(no), lock),
                    refundStarted), FinanceError.REFUND_CREDIT_UNVERIFIED);
        }
        require(!invoiceEligibility.blocksRefund(order), FinanceError.REFUND_INVOICE_BLOCKED);
        return new CheckedBalance(balance, receivableOnly);
    }

    private AfterSaleCases.Head lockedCase(String orderNo, String afterSaleNo) {
        require(locks.lockOrder(orderNo) != null, FinanceError.REFUND_ORDER_NOT_FOUND);
        var head = cases.heads(orderNo).stream().filter(h -> h.no().equals(afterSaleNo)).findFirst().orElse(null);
        require(head != null && CASE.matches(head.no(), head.id()) && orderNo.equals(head.orderNo())
                && "RETURN_REFUND".equals(head.type()), FinanceError.REFUND_CASE_NOT_FOUND);
        return head;
    }

    private OrderHead inspectedOrder(AfterSaleCases.Head head) {
        require("INSPECTING".equals(head.status()), FinanceError.REFUND_NOT_INSPECTED);
        // 公共售后保存下单人和俱乐部快照。代办员工或现任负责人变化，不能改变原交易归属。
        var order = releasedOrder(head.orderNo());
        require(order.userNo() != null && order.userNo().equals(head.userNo())
                && Objects.equals(order.clubCode(), head.clubCode()), FinanceError.REFUND_OWNER_MISMATCH);
        return order;
    }

    /** 销售结案事务内重验原始凭证，禁止用写入式清算补齐缺失记录。 */
    Entry verifyPosted(String orderNo, String afterSaleNo) {
        var head = lockedCase(orderNo, afterSaleNo);
        var order = inspectedOrder(head);
        var entries = returns.entries(orderNo);
        var entry = entries.stream().filter(e -> afterSaleNo.equals(e.afterSaleNo())).findFirst().orElse(null);
        require(entry != null && "COMPLETED".equals(entry.status()), FinanceError.REFUND_UNSETTLED);
        var lines = orders.lines(order.id());
        var inspected = inspectedQuantities(head, lines);
        var checked = checkedBalance(order, true, true, entries);
        var balance = checked.bill();
        ReturnQuote.verifyPosted(order, lines, balance, checked.receivableOnly(), credit.find(orderNo, true), entries, returns.parts(orderNo),
                afterSaleNo, inspected);
        if ("REFUND_CASH".equals(entry.kind())) {
            var payment = originalPayment(orderNo, balance);
            require(payment.number().equals(entry.paymentNo()) && order.pricingVersion().equals(payment.priceVersion())
                    && entry.refundedAt() != null && !entry.refundedAt().isBefore(payment.paidAt()),
                    FinanceError.REFUND_ORIGINAL_MISMATCH);
        } else {
            require(order.settlementMode() == OrderSettlementMode.CREDIT, FinanceError.REFUND_ADJUSTMENT_FORBIDDEN);
            if (!checked.receivableOnly()) credit.verifyRelease(orderNo, afterSaleNo, entry.amount());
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
                        quote.priceVersion(), selected.get(line.itemId()), line.available())) == 1, FinanceError.REFUND_ALLOCATION_FAILED);
            }
        }
        if (refund) {
            require(returns.reserve(id, entry) == 1, FinanceError.REFUND_TASK_FAILED);
            require(returns.startAttempt(ids.nextId(), entry.refundNo(), 1) == 1, FinanceError.REFUND_ATTEMPT_SAVE_FAILED);
        } else {
            // 仅原合同要求占额时才释放，缺旧预占已由 ReturnQuote 拒绝。
            require(quote.adjustment().compareTo(entry.amount()) == 0
                    && (quote.release().signum() == 0 || quote.release().compareTo(entry.amount()) == 0),
                    FinanceError.REFUND_CREDIT_RELEASE_MISMATCH);
            require(returns.reduce(entry, balance.version()) == 1, FinanceError.REFUND_ACCOUNT_CHANGED);
            if (quote.release().signum() > 0) credit.release(orderNo, afterSaleNo, quote.release());
        }
        require(returns.addEntry(entry) == 1, FinanceError.REFUND_POSTING_FAILED);
        if (refund) saveProgress(orderNo, payment, balance);
        returns.posted(orderNo, afterSaleNo);
        return instruction(entry);
    }

    private Map<Long, Integer> inspectedQuantities(AfterSaleCases.Head head, List<OrderReadLine> lines) {
        // 同一实购行可分批退。同号赠品、验收错货和跨单行均不得进入原实购行分摊。
        record Source(String kind, long id) {}
        var skus = new HashMap<Source, String>();
        for (var line : lines) {
            require(skus.put(new Source(line.itemKind(), line.id()), line.skuCode()) == null, FinanceError.REFUND_SOURCE_DUPLICATE);
        }
        var items = cases.items(List.of(head.orderNo())).stream().filter(i -> head.no().equals(i.no())).toList();
        // 赠品有差异时保留售后核对，赠品的拒收或短收记录不能用于证明实购核收。
        var differences = new HashSet<Long>();
        for (var item : items) {
            if ("GIFT".equals(item.kind()) && "DIFFERENCE".equals(item.progress())) differences.add(item.id());
        }
        // 同一事件可验收多行，同一行也可分次验收。重复的事件明细不能凑足核准件数。
        record CheckKey(long eventId, long itemId) {}
        var checked = new HashSet<CheckKey>();
        var checks = new HashMap<Long, Long>();
        for (var event : cases.events(head.no())) {
            if ("WAREHOUSE_CHECK".equals(event.stage())) {
                if (head.no().equals(event.no()) && differences.contains(event.itemId())) continue;
                require(head.no().equals(event.no()) && event.itemId() != null && "QUALIFIED".equals(event.quality())
                        && event.quantity() != null && event.quantity() > 0, FinanceError.REFUND_CHECK_MISMATCH);
                require(checked.add(new CheckKey(event.id(), event.itemId())), FinanceError.REFUND_CHECK_DUPLICATE);
                checks.merge(event.itemId(), event.quantity().longValue(), Math::addExact);
            }
        }
        var selected = new HashMap<Long, Integer>();
        for (var item : items) {
            require(head.orderNo().equals(item.orderNo()) && ("SALE".equals(item.kind()) || "GIFT".equals(item.kind()))
                    && item.skuCode() != null && item.skuCode().equals(skus.get(new Source(item.kind(), item.sourceId()))),
                    FinanceError.REFUND_SKU_MISMATCH);
            if ("GIFT".equals(item.kind()) && !"DONE".equals(item.progress())) {
                require(item.approved() > 0 && item.applied() == item.approved()
                        && ("WAITING".equals(item.progress()) && item.received() == 0
                            || differences.contains(item.id()) && item.received() >= 0 && item.received() <= item.approved()),
                        FinanceError.REFUND_LINES_UNVERIFIED);
                continue;
            }
            require("DONE".equals(item.progress()) && item.approved() > 0
                    && item.received() == item.approved() && item.applied() >= item.approved(), FinanceError.REFUND_LINES_UNVERIFIED);
            require(Objects.equals(checks.remove(item.id()), (long) item.received()), FinanceError.REFUND_CHECK_MISMATCH);
            if ("GIFT".equals(item.kind())) continue;
            long quantity = (long) selected.getOrDefault(item.sourceId(), 0) + item.received();
            require(quantity <= Integer.MAX_VALUE, FinanceError.REFUND_QUANTITY_OVERFLOW);
            selected.put(item.sourceId(), (int) quantity);
        }
        require(!selected.isEmpty(), FinanceError.REFUND_GIFT_ONLY);
        require(checks.isEmpty(), FinanceError.REFUND_CHECK_UNMATCHED);
        return selected;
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
        require(FinanceNumber.validExternalSerial(channelNo), FinanceError.REFUND_CHANNEL_INVALID);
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
        require(FinanceNumber.validExternalSerial(failureCode) && failureCode.length() <= 64, FinanceError.REFUND_FAILURE_INVALID);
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
                && FinanceNumber.validExternalSerial(entry.failureCode()), FinanceError.REFUND_RETRY_FORBIDDEN);
        var order = orders.find(entry.orderNo());
        require(order != null && !invoiceEligibility.blocksRefund(order),
                FinanceError.REFUND_INVOICE_BLOCKED);
        var balance = confirmedBalance(entry);
        var payment = originalPayment(entry.orderNo(), balance);
        require(returns.changeStatus(entry, "PENDING") == 1, FinanceError.REFUND_RETRY_CHANGED);
        if (returns.startAttempt(ids.nextId(), entry.refundNo(), Math.addExact(failed.attemptNo(), 1)) != 1) {
            var window = returns.receiptWindow(entry.refundNo(), failed.attemptNo());
            if (window != null && entry.notifiedAt().isAfter(window.databaseNow())) {
                throw receiptError(entry, failed, FinanceError.REFUND_FUTURE_TIME);
            }
            throw receiptError(entry, failed, FinanceError.REFUND_RETRY_CHANGED);
        }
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
                && entry.channelNo() == null && entry.refundedAt() == null, FinanceError.REFUND_DISPATCH_CONFLICT);
        var order = orders.find(entry.orderNo());
        require(order != null && !invoiceEligibility.blocksRefund(order), FinanceError.REFUND_INVOICE_BLOCKED);
        var balance = confirmedBalance(entry);
        var payment = originalPayment(entry.orderNo(), balance);
        require(payment.number().equals(attempt.paymentNo()), FinanceError.REFUND_PAYMENT_CHANGED);
        progressFact(entry.orderNo(), payment, balance);
    }

    private Entry locked(Attempt attempt) {
        require(attempt != null && attempt.attemptNo() > 0 && REFUND.parse(attempt.refundNo()).isPresent()
                && PAYMENT.parse(attempt.paymentNo()).isPresent() && locks.lockOrder(attempt.orderNo()) != null,
                FinanceError.REFUND_CREDENTIAL_INVALID);
        var entry = returns.entries(attempt.orderNo()).stream()
                .filter(e -> attempt.refundNo().equals(e.refundNo())).findFirst().orElse(null);
        require(entry != null && attempt.orderNo().equals(entry.orderNo())
                && ("REFUND_CASH".equals(entry.kind()) || "CANCEL_REFUND".equals(entry.kind())),
                FinanceError.REFUND_RECORD_NOT_FOUND);
        if (!attempt.paymentNo().equals(entry.paymentNo())) {
            throw receiptError(entry, attempt, FinanceError.REFUND_RECEIPT_PAYMENT_MISMATCH);
        }
        if (entry.amount().signum() <= 0 || entry.refundAmount() == null
                || entry.refundAmount().compareTo(entry.amount()) != 0) {
            throw receiptError(entry, attempt, FinanceError.REFUND_APPLICATION_AMOUNT_INVALID);
        }
        if (entry.amount().compareTo(ReturnSettlement.money(attempt.amount())) != 0) {
            throw receiptError(entry, attempt, FinanceError.REFUND_AMOUNT_MISMATCH);
        }
        if (entry.attemptNo() != null && !Objects.equals(entry.refundStatus(), entry.attemptStatus())) {
            throw receiptError(entry, attempt, FinanceError.REFUND_STATUS_MISMATCH);
        }
        return entry;
    }

    private LedgerBalance confirmedBalance(Entry entry) {
        var balance = ledgers.receivableByOrder(entry.orderNo(), true);
        require(balance != null && balance.accountNo().equals(entry.receivableNo())
                && ledgers.confirmed(balance.accountNo()) && !returns.unresolved(entry.orderNo()), FinanceError.REFUND_RECEIPT_CHANGED);
        return balance;
    }

    private void handle(Attempt attempt, String status, String channelNo, String code, Instant at) {
        var entry = locked(attempt);
        if (at == null) throw receiptError(entry, attempt, FinanceError.REFUND_MISSING_TIME);
        if (instruction(entry).attemptNo() != attempt.attemptNo()) {
            throw receiptError(entry, attempt, FinanceError.REFUND_STALE_ATTEMPT);
        }
        var time = LocalDateTime.ofInstant(at, ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        boolean success = "SUCCEEDED".equals(status);
        if (status.equals(entry.refundStatus())) {
            require((success ? "COMPLETED" : "PENDING").equals(entry.status()), FinanceError.REFUND_DUPLICATE_CONFLICT);
            if (success && !channelNo.equals(entry.channelNo())) {
                throw receiptError(entry, attempt, FinanceError.REFUND_REPLAY_CHANNEL_CHANGED);
            }
            if (!time.equals(success ? entry.refundedAt() : entry.notifiedAt())) {
                throw receiptError(entry, attempt, FinanceError.REFUND_REPLAY_TIME_CHANGED);
            }
            if (!success && !Objects.equals(code, entry.failureCode())) {
                throw receiptError(entry, attempt, FinanceError.REFUND_REPLAY_FAILURE_CHANGED);
            }
            return;
        }
        require("PENDING".equals(entry.status()) && ("PENDING".equals(entry.refundStatus())
                || "PROCESSING".equals(entry.refundStatus())), FinanceError.REFUND_STATE_CHANGED);
        var balance = confirmedBalance(entry);
        var payment = originalPayment(entry.orderNo(), balance);
        require(attempt.paymentNo().equals(payment.number()), FinanceError.REFUND_ORIGINAL_CHANGED);
        if (time.isBefore(payment.paidAt())) {
            throw receiptError(entry, attempt, FinanceError.REFUND_BEFORE_PAYMENT);
        }
        // 旧待处理任务仅在收到第一轮真实结果时补记。处理中已不可能补建首轮，凭证缺失需复核。
        if (entry.attemptNo() == null) {
            if (!"PENDING".equals(entry.refundStatus())) {
                throw receiptError(entry, attempt, FinanceError.REFUND_NO_ATTEMPT);
            }
            require(returns.startAttempt(ids.nextId(), entry.refundNo(), 1) == 1, FinanceError.REFUND_TASK_CHANGED);
        }
        if (returns.recordAttempt(entry, attempt.attemptNo(), status, code, time) != 1) {
            throw rejectedReceipt(entry, attempt, time);
        }
        require(success ? returns.complete(entry, channelNo, time) == 2 : returns.changeStatus(entry, status) == 1,
                FinanceError.REFUND_STATE_CHANGED);
        saveProgress(entry.orderNo(), payment, balance);
    }

    // 失败后才按原轮次取证。只解释可验证的原因，不改动回执时间或放宽数据库条件。
    private BizException rejectedReceipt(Entry entry, Attempt attempt, LocalDateTime time) {
        var window = returns.receiptWindow(entry.refundNo(), attempt.attemptNo());
        if (window == null) {
            return receiptError(entry, attempt, FinanceError.REFUND_NO_ATTEMPT);
        }
        if (time.isBefore(window.startedAt())) {
            return receiptError(entry, attempt, FinanceError.REFUND_BEFORE_START);
        }
        if (window.notifiedAt() != null && time.isBefore(window.notifiedAt())) {
            return receiptError(entry, attempt, FinanceError.REFUND_OUT_OF_ORDER);
        }
        if (time.isAfter(window.databaseNow())) {
            return receiptError(entry, attempt, FinanceError.REFUND_FUTURE_TIME);
        }
        return receiptError(entry, attempt, FinanceError.REFUND_WRITE_CONFLICT);
    }

    private static BizException receiptError(Entry entry, Attempt attempt, FinanceError error) {
        LOG.warn("退款回执未登记，订单号={}，退款单号={}，回执轮次={}，记录轮次={}，原因={}",
                entry.orderNo(), entry.refundNo(), attempt.attemptNo(), entry.attemptNo(), error.number());
        return error.exception();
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
        if (!LedgerPolicy.cashMatched(bill, order, transactions)
                || !transactions.getFirst().transactionNo().equals(bill.receiptTransactionNo())) return false;
        // 原核销凭据能证明已经付款，但不能据此在付款之前关单、停发或发起退款。
        var payment = transactions.getFirst();
        if (payment.paidAt().isAfter(payment.checkedAt()) || order.paidAt().isAfter(payment.checkedAt())) {
            if (lock) throw FinanceError.REFUND_PAYMENT_CLOCK_SKEW.exception();
            return false;
        }
        return true;
    }

    /** 调用方已持有原订单锁、确认仓储停发并登记本人撤销，任一步失败均随外层事务回滚。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Instruction refundCancellation(String no) {
        var order = orders.find(no);
        require(order != null && no.equals(order.orderNo()) && order.workflowStatus() == OrderWorkflowStatus.CANCELLED
                && order.settlementMode() == OrderSettlementMode.CASH && order.paidAt() != null
                && order.closedAt() != null && order.completedAt() == null && returns.entries(no).isEmpty()
                && !invoiceEligibility.blocksRefund(order) && cases.heads(no).isEmpty()
                && !returns.unresolved(no) && finance.refunds(no).isEmpty(), FinanceError.REFUND_CANCEL_FORBIDDEN);
        var balance = ledgers.receivableByOrder(no, true);
        require(balance != null && balance.status() == LedgerStatus.PAID && ledgers.confirmed(balance.accountNo())
                && balance.paidAmount().compareTo(order.payableAmount()) == 0, FinanceError.REFUND_RECEIPT_CHANGED);
        var payment = originalPayment(no, balance);
        require(!order.closedAt().isBefore(order.paidAt()) && !order.closedAt().isBefore(payment.paidAt()),
                FinanceError.REFUND_PAYMENT_CLOCK_SKEW);
        long id = ids.nextId();
        var entry = new Entry(ids.nextId(), no, null, balance.accountNo(), "CANCEL_REFUND", payment.amount(),
                "PENDING", REFUND.format(id), payment.number(), null, null, null);
        require(returns.reserve(id, entry) == 1 && returns.startAttempt(ids.nextId(), entry.refundNo(), 1) == 1
                && returns.addEntry(entry) == 1, FinanceError.REFUND_CANCEL_FAILED);
        saveProgress(no, payment, balance);
        return instruction(entry);
    }

    private OrderReturns.Payment originalPayment(String orderNo, LedgerBalance balance) {
        var payments = returns.payments(orderNo);
        require("WECHAT".equals(balance.receiptChannel()), FinanceError.REFUND_WECHAT_REQUIRED);
        require(payments.size() == 1, FinanceError.REFUND_PAYMENT_COUNT_INVALID);
        var p = payments.getFirst();
        require(PAYMENT.matches(p.number(), p.id()) && FinanceNumber.validExternalSerial(p.channelNo())
                && p.channelNo().equals(balance.receiptTransactionNo()), FinanceError.REFUND_RECEIVED_MISMATCH);
        require(p.amount().compareTo(balance.paidAmount()) == 0, FinanceError.REFUND_PAYMENT_AMOUNT_CHANGED);
        return p;
    }

    /** 在同一订单锁内按售后调整与退款流水重新汇总。冲减应收不出款，异常关联不推进订单。 */
    private void saveProgress(String orderNo, OrderReturns.Payment payment, LedgerBalance balance) {
        require(progress.save(progressFact(orderNo, payment, balance)) == 1, FinanceError.REFUND_PROGRESS_CHANGED);
    }

    private TradeOrderRefunds.Progress progressFact(String orderNo, OrderReturns.Payment payment, LedgerBalance balance) {
        var order = orders.find(orderNo);
        require(order != null && orderNo.equals(order.orderNo()), FinanceError.REFUND_ORDER_CHANGED);
        require(order.pricingVersion() != null && order.pricingVersion().equals(payment.priceVersion()),
                FinanceError.REFUND_PRICE_VERSION_CHANGED);
        require(LedgerPolicy.matchesAmount(balance, order), FinanceError.REFUND_ACCOUNT_CHANGED);
        var entries = returns.entries(orderNo);
        boolean cancellation = order.workflowStatus() == OrderWorkflowStatus.CANCELLED;
        require(cancellation ? order.settlementMode() == OrderSettlementMode.CASH && order.paidAt() != null
                    && order.closedAt() != null && entries.size() == 1 && entries.getFirst().afterSaleNo() == null
                    && entries.getFirst().amount().compareTo(payment.amount()) == 0
                    && order.payableAmount().compareTo(payment.amount()) == 0
                : order.paymentStage() == OrderPaymentStage.RELEASED && order.closedAt() == null,
                FinanceError.REFUND_ORDER_FORBIDDEN);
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
                    FinanceError.REFUND_TRANSACTION_MISMATCH);
            if ("COMPLETED".equals(entry.status())) {
                require("SUCCEEDED".equals(entry.refundStatus()) && entry.refundedAt() != null
                        && FinanceNumber.validExternalSerial(entry.channelNo()), FinanceError.REFUND_SUCCESS_MISMATCH);
                succeeded = succeeded.add(entry.amount());
                continue;
            }
            require("PENDING".equals(entry.status()) && entry.channelNo() == null && entry.refundedAt() == null,
                    FinanceError.REFUND_PENDING_MISMATCH);
            if ("FAILED".equals(entry.refundStatus())) {
                require("FAILED".equals(entry.attemptStatus()) && entry.notifiedAt() != null, FinanceError.REFUND_FAILURE_MISSING);
                failed = failed.add(entry.amount());
            } else {
                require("PENDING".equals(entry.refundStatus()) || "PROCESSING".equals(entry.refundStatus()),
                        FinanceError.REFUND_STATUS_INVALID);
                pending = pending.add(entry.amount());
            }
        }
        require(pending.add(succeeded).add(failed).compareTo(balance.paidAmount()) <= 0, FinanceError.REFUND_TOTAL_EXCEEDED);
        return new TradeOrderRefunds.Progress(orderNo, order.version(), balance.paidAmount(),
                pending, succeeded, failed.signum() > 0);
    }
}
