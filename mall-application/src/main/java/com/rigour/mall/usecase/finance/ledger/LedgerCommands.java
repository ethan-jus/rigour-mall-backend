package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.credit.api.CreditRepayments;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.finance.api.ledger.LedgerPosting;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.trade.AdminOrderIdempotency;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 收款与付款的应用事务。请求防重、财务流水、核销、附件引用和操作审计原子提交。 */
@Service
public class LedgerCommands {
    private static final Logger LOG = LoggerFactory.getLogger(LedgerCommands.class);
    private final CreditEvidence contracts;
    private final FinanceLedgers ledgers;
    private final TradeOrderReads orders;
    private final TradeOrderAdministration orderWrites;
    private final AdminOrderIdempotency requests;
    private final StaffPlatform staff;
    private final LedgerEvidence evidence;
    private final CreditRepayments repayments;
    private final ReceivableReturns returns;

    LedgerCommands(FinanceLedgers ledgers, TradeOrderReads orders, TradeOrderAdministration orderWrites,
                   AdminOrderIdempotency requests, StaffPlatform staff, LedgerEvidence evidence,
                   CreditRepayments repayments, ReceivableReturns returns, CreditEvidence contracts) {
        this.contracts = contracts;
        this.repayments = repayments;
        this.returns = returns;
        this.ledgers = ledgers;
        this.orders = orders;
        this.orderWrites = orderWrites;
        this.requests = requests;
        this.staff = staff;
        this.evidence = evidence;
    }

    /** 单笔确认与批量确认走相同的锁、版本和支付校验，单笔权限不自动授予批量操作。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LedgerResult receive(Actor actor, String key, String no, LedgerConfirmation input) {
        LedgerPolicy.require(actor, "receivables", "confirm");
        var item = new ReceivableItem(no, input.version(), input.transactionNo(), input.amount(), input.fileKeys());
        return run(actor, key, "LEDGER_RECEIVE", List.of(item), () -> allocate(actor, List.of(item), false));
    }

    /** 批量确认整批成功或整批回滚。先锁同批订单再锁应收，避免逐行读用户和商品。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LedgerResult batch(Actor actor, String key, ReceivableBatch input) {
        LedgerPolicy.require(actor, "receivables", "batchConfirm");
        if (input.items() == null || input.items().isEmpty() || input.items().size() > 100) {
            throw FinanceError.COLLECTION_BATCH_SIZE_INVALID.field("items");
        }
        return run(actor, key, "LEDGER_RECEIVE_BATCH", input, () -> allocate(actor, input.items(), true));
    }

    private LedgerResult allocate(Actor actor, List<ReceivableItem> items, boolean batch) {
        var numbers = new HashSet<String>();
        var serials = new HashSet<String>();
        int index = 0;
        for (var item : items) {
            String path = batch ? "items[" + index++ + "]." : "";
            if (item == null || item.receivableNo() == null || item.receivableNo().isBlank()
                    || item.receivableNo().length() > 32 || !numbers.add(item.receivableNo())) {
                throw FinanceError.RECEIVABLE_NUMBER_INVALID.field(path + "receivableNo");
            }
            validate(item.confirmation(), path);
            if (!serials.add(item.transactionNo())) {
                throw FinanceError.COLLECTION_BATCH_DUPLICATE.field(path + "transactionNo");
            }
        }
        LOG.info("核验收款，员工={}，应收笔数={}，确认合计={}", actor.access().id(), items.size(),
                items.stream().map(ReceivableItem::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
        // 与开票共用锁顺序。第一次查询只定位订单，锁定后按最新提交结果复核。
        var orderNos = ledgers.orderNumbers(List.copyOf(numbers)).stream().sorted().toList();
        if (orderNos.size() != numbers.size()) {
            throw FinanceError.RECEIVABLE_NOT_FOUND.exception();
        }
        for (String orderNo : orderNos) {
            if (orderWrites.lockOrder(orderNo) == null) {
                throw FinanceError.COLLECTION_ORDER_INVALID.exception();
            }
        }
        var balances = ledgers.lockReceivables(List.copyOf(numbers)).stream()
                .collect(Collectors.toMap(LedgerBalance::accountNo, Function.identity()));
        if (!balances.keySet().equals(numbers)
                || !balances.values().stream().map(LedgerBalance::orderNo).sorted().toList().equals(orderNos)) {
            throw FinanceError.RECEIVABLE_ORDER_CHANGED.exception();
        }
        var heads = orders.heads(orderNos).stream().collect(Collectors.toMap(OrderHead::orderNo, Function.identity()));
        var signed = contracts.load(heads.values(), true);
        var pendingReturns = returns.pending(balances.values(), heads);
        var payments = ledgers.collectionTransactions(orderNos, true).stream().collect(Collectors.groupingBy(LedgerTransaction::orderNo));
        var postings = new ArrayList<LedgerPosting>();
        for (var item : items) {
            var row = balances.get(item.receivableNo());
            checkVersion(row, item.version());
            var order = heads.get(row.orderNo());
            var matches = payments.getOrDefault(row.orderNo(), List.of());
            if (order != null && order.settlementMode() == OrderSettlementMode.CASH) {
                throw FinanceError.COLLECTION_CASH_FORBIDDEN.exception();
            }
            var blocked = LedgerPolicy.collectionError(row, order, matches);
            if (blocked == null) blocked = CreditEvidence.contractError(order, row.dueDate(), signed);
            if (blocked == null && pendingReturns.contains(row.orderNo())) blocked = FinanceError.COLLECTION_RETURN_PENDING;
            if (blocked != null) {
                throw blocked.exception((batch ? row.accountNo() + "：" : "") + blocked.detail());
            }
            if (LedgerPolicy.unpaid(row).compareTo(item.amount()) != 0) {
                throw FinanceError.COLLECTION_FULL_AMOUNT_REQUIRED.field(batch ? "items[" + postings.size() + "].amount" : "amount");
            }
            LedgerTransaction txn = matches.isEmpty() ? null : matches.getFirst();
            if (txn != null && !txn.transactionNo().equals(item.transactionNo())) {
                throw FinanceError.COLLECTION_TRANSACTION_MISMATCH.exception();
            }
            postings.add(new LedgerPosting(row, actor.access().id(), item.transactionNo(),
                    txn == null ? "BANK_TRANSFER" : txn.channel(), txn == null, item.amount(),
                    txn == null ? LocalDateTime.now(ZoneOffset.UTC) : txn.paidAt(),
                    evidence.resolve(actor, row, item.fileKeys())));
        }
        ledgers.receive(postings);
        var paid = postings.stream().filter(post -> !signed.get(heads.get(post.balance().orderNo()).id()).receivableOnly())
                .map(post -> {
            var bill = post.balance();
            return new CreditRepayments.Payment(bill.orderNo(), bill.clubCode(), bill.accountNo(),
                    heads.get(bill.orderNo()).payableAmount(), post.amount());
        }).toList();
        int released = paid.isEmpty() ? 0 : repayments.release(paid, actor.access().id());
        LOG.info("全额收款核销，员工={}，核销笔数={}，本次释放笔数={}", actor.access().id(), items.size(), released);
        staff.record(actor, "订单账款", "确认收款", "核销 " + items.size() + " 笔" + (released == 0 ? "" : "，释放历史授信 " + released + " 笔") + "，首单 " + items.getFirst().receivableNo(), true);
        return new LedgerResult(items.size());
    }

    /** 付款只登记真实银行流水，不能超出本单当前未付余额。 */
    @Transactional
    public LedgerResult pay(Actor actor, String key, String no, LedgerConfirmation input) {
        LedgerPolicy.require(actor, "payables", "confirm");
        validate(input, "");
        return run(actor, key, "LEDGER_PAY", List.of(no, input), () -> {
            LOG.info("确认付款，员工={}，账款版本={}，登记金额={}", actor.access().id(), input.version(), input.amount());
            var balance = LedgerPolicy.existing(ledgers.payable(no, true));
            checkVersion(balance, input.version());
            if (!balance.paymentConsistent() && balance.status() != LedgerStatus.CLOSED) {
                throw FinanceError.PAYABLE_DETAIL_MISMATCH.exception();
            }
            if (!LedgerPolicy.open(balance)) {
                throw FinanceError.PAYABLE_NOT_OPEN.exception();
            }
            if (input.amount().compareTo(LedgerPolicy.unpaid(balance)) > 0) {
                throw FinanceError.PAYABLE_AMOUNT_EXCEEDED.field("amount");
            }
            ledgers.pay(new LedgerPosting(balance, actor.access().id(), input.transactionNo(), null, false, input.amount(),
                    LocalDateTime.now(ZoneOffset.UTC), evidence.resolve(actor, balance, input.fileKeys())));
            staff.record(actor, "供应商账款", "确认付款", balance.accountNo(), true);
            return new LedgerResult(1);
        });
    }

    /** 已结清账款补传图片只追加凭证，不重复确认付款。 */
    @Transactional
    public LedgerResult supplement(Actor actor, String key, String no, PaymentSupplement input) {
        LedgerPolicy.require(actor, "payables", "supplement");
        if (input.fileKeys() == null || input.fileKeys().isEmpty()) {
            throw FinanceError.PROOF_REQUIRED.field("fileKeys");
        }
        return run(actor, key, "LEDGER_SUPPLEMENT", List.of(no, input), () -> {
            LOG.info("补传付款凭证，员工={}，版本={}，照片数={}", actor.access().id(), input.version(), input.fileKeys().size());
            var balance = LedgerPolicy.existing(ledgers.payable(no, true));
            checkVersion(balance, input.version());
            if (!LedgerPolicy.supplementable(balance)) {
                throw FinanceError.PROOF_SUPPLEMENT_FORBIDDEN.exception();
            }
            ledgers.supplement(balance, actor.access().id(), evidence.resolve(actor, balance, input.fileKeys()));
            staff.record(actor, "供应商账款", "补传付款凭证", balance.accountNo(), true);
            return new LedgerResult(1);
        });
    }

    private LedgerResult run(Actor actor, String key, String action, Object input, Supplier<LedgerResult> operation) {
        try {
            LedgerResult result = requests.run(actor.access().id(), action, key, input, LedgerResult.class, operation);
            LOG.info("财务账款处理结果，员工={}，动作={}，确认笔数={}", actor.access().id(), action, result.confirmedCount());
            return result;
        } catch (DuplicateKeyException duplicate) {
            LOG.warn("财务流水重复登记，员工={}，动作={}", actor.access().id(), action);
            throw FinanceError.LEDGER_ENTRY_EXISTS.exception();
        }
    }

    private static void checkVersion(LedgerBalance row, long version) {
        if (version != row.version()) {
            throw FinanceError.LEDGER_VERSION_CHANGED.exception();
        }
    }

    private static void validate(LedgerConfirmation input, String path) {
        if (input.version() < 1) throw FinanceError.LEDGER_VERSION_INVALID.field(path + "version");
        String no = input.transactionNo();
        if (!FinanceNumber.validExternalSerial(no)) {
            throw FinanceError.LEDGER_TRANSACTION_INVALID.field(path + "transactionNo");
        }
        BigDecimal amount = input.amount();
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2 || amount.precision() - (long) amount.scale() > 16) {
            throw FinanceError.LEDGER_AMOUNT_INVALID.field(path + "amount");
        }
    }
}
