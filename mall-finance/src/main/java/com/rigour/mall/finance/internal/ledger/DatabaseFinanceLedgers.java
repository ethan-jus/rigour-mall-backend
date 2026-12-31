package com.rigour.mall.finance.internal.ledger;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.ledger.CashPaymentCandidate;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerGroup;
import com.rigour.mall.finance.api.ledger.OpenReceivable;
import com.rigour.mall.finance.api.ledger.LedgerHistoryLine;
import com.rigour.mall.finance.api.ledger.LedgerPosting;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.finance.api.ledger.LedgerVoucherFile;
import com.rigour.mall.finance.api.ledger.PayableTerms;
import com.rigour.mall.finance.api.ledger.PurchaseSettlement;
import com.rigour.mall.finance.internal.FinanceAmounts;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 账款领域内收付款入账。资金与附件同事务，任何行未更新都回滚。 */
@Service
class DatabaseFinanceLedgers implements FinanceLedgers {
    private final LedgerMapper ledger;
    private final LedgerReceiptMapper receipts;
    private final LedgerAllocationMapper allocations;
    private final LedgerPaymentMapper payments;
    private final IdGenerator ids;

    DatabaseFinanceLedgers(LedgerMapper ledger, LedgerReceiptMapper receipts, LedgerAllocationMapper allocations,
                           LedgerPaymentMapper payments, IdGenerator ids) {
        this.ledger = ledger;
        this.receipts = receipts;
        this.allocations = allocations;
        this.payments = payments;
        this.ids = ids;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PurchaseSettlement.Result recognize(PurchaseSettlement input, long actor) {
        if (input == null || actor <= 0 || !valid(input.settlementNo(), 64) || !valid(input.receiptNo(), 32)
                || !valid(input.supplierCode(), 64) || input.qualifiedQty() <= 0 || !valid(input.settlementMode(), 64)
                || input.taxRate() != null && !valid(input.taxRate(), 32)
                || input.invoiceType() != null && !valid(input.invoiceType(), 64)) {
            throw FinanceError.PAYABLE_EVIDENCE_INVALID.exception();
        }
        FinanceAmounts.requirePositive(input.amount());
        long id = ids.nextId();
        String bill = FinanceNumber.SUPPLIER_PAYABLE.generate(id);
        ledger.claimSettlement(ids.nextId(), bill, input, actor);
        String claimed = ledger.claimedPayable(input);
        if (bill.equals(claimed)) {
            if (ledger.openPayable(id, bill, input, actor) != 1) {
                throw FinanceError.PAYABLE_TERMS_CONFLICT.exception();
            }
            return new PurchaseSettlement.Result(bill, true);
        }
        if (claimed == null || !ledger.sameSettlement(claimed, input)) {
            throw FinanceError.PAYABLE_TERMS_CONFLICT.exception();
        }
        return new PurchaseSettlement.Result(claimed, false);
    }

    @Override
    public List<LedgerGroup> groups(boolean receivable, Boolean pendingInvoice) {
        return ledger.groups(receivable, pendingInvoice);
    }

    @Override
    public List<LedgerBalance> page(boolean receivable, LedgerStatus status, Boolean pendingInvoice, long offset, int size) {
        return receivable ? receivablesByIds(ledger.orderedReceivableIds(status, size, offset))
                : payablesByIds(ledger.orderedPayableIds(status, pendingInvoice, size, offset));
    }

    @Override
    public List<OpenReceivable> outstanding(LedgerStatus status, Long before, int size) {
        return ledger.outstanding(status, before, size);
    }

    @Override
    public LedgerBalance receivable(String no, boolean lock) {
        return ledger.receivables(List.of(no), null, 1, lock).stream().findFirst().orElse(null);
    }

    @Override
    public LedgerBalance receivableByOrder(String no, boolean lock) {
        return no == null ? null : ledger.receivables(null, no, 1, lock).stream().findFirst().orElse(null);
    }

    @Override
    public LedgerBalance payable(String no, boolean lock) {
        return no == null ? null : ledger.payables(no, null, lock).stream().findFirst().orElse(null);
    }

    @Override
    public Map<String, PayableTerms> terms(List<String> numbers) {
        return numbers.isEmpty() ? Map.of() : ledger.terms(numbers, false).stream()
                .collect(Collectors.toMap(PayableTerms::payableNo, Function.identity()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void markInvoicePending(String payableNo, String supplierCode, long version, long actorId) {
        if (version < 1) {
            throw FinanceError.LEDGER_VERSION_INVALID.field("version");
        }
        if (actorId <= 0 || !valid(payableNo, 32) || !valid(supplierCode, 64)) {
            throw FinanceError.PAYABLE_EVIDENCE_INVALID.exception();
        }
        // 与收票、付款共用应付行锁。先核实归属和当前状态，再判断重复事件，避免已收票退回待开。
        var bill = payable(payableNo, true);
        if (bill == null || !payableNo.equals(bill.accountNo())) {
            throw FinanceError.PAYABLE_NOT_FOUND.exception();
        }
        if (!supplierCode.equals(bill.supplierCode())) {
            throw FinanceError.PAYABLE_ACCEPTANCE_MISMATCH.exception();
        }
        if (bill.status() == LedgerStatus.CLOSED) {
            throw FinanceError.PAYABLE_CLOSED.exception();
        }
        if (bill.invoiceNo() != null) {
            throw FinanceError.INVOICE_UPDATED.exception();
        }
        if (bill.invoicePending() && version <= bill.version()) {
            return;
        }
        if (version != bill.version() || ledger.markInvoicePending(payableNo, supplierCode, version, actorId) != 1) {
            throw FinanceError.PAYABLE_VERSION_CHANGED.exception();
        }
    }

    /** 仅锁定已有且来源一致的应付。不生成新单，也不让晚到或重复事件覆盖已确认的结算条件。 */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void captureTerms(PayableTerms.Confirmed event) {
        var terms = event.terms();
        if (terms == null || event.actorId() <= 0 || !valid(terms.payableNo(), 32)
                || !valid(terms.purchaseNo(), 32) || !valid(terms.supplierCode(), 64)
                || !valid(terms.settlementMode(), 64) || terms.taxRate() != null && !valid(terms.taxRate(), 32)
                || terms.invoiceType() != null && !valid(terms.invoiceType(), 64)) {
            throw FinanceError.PAYABLE_EVIDENCE_INVALID.exception();
        }
        var bill = payable(terms.payableNo(), true);
        if (bill == null || !terms.payableNo().equals(bill.accountNo()) || !terms.purchaseNo().equals(bill.purchaseNo())
                || !terms.supplierCode().equals(bill.supplierCode())) {
            throw FinanceError.PAYABLE_ACCEPTANCE_MISMATCH.exception();
        }
        var saved = ledger.terms(List.of(terms.payableNo()), true);
        if (saved.size() == 1 && terms.equals(saved.getFirst())) return;
        if (!saved.isEmpty() || bill.invoiceNo() != null || !bill.paymentConsistent()
                || ledger.captureTerms(terms, event.actorId(), bill.version()) != 1) {
            throw FinanceError.PAYABLE_TERMS_CONFLICT.exception();
        }
    }

    private static boolean valid(String value, int length) {
        return value != null && !value.isBlank() && value.equals(value.strip()) && value.length() <= length
                && value.codePoints().noneMatch(Character::isISOControl);
    }

    @Override
    public boolean confirmed(String no) {
        return ledger.confirmed(no);
    }

    @Override
    public List<String> orderNumbers(List<String> receivableNos) {
        return receivableNos.isEmpty() ? List.of() : ledger.orderNumbers(receivableNos);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<LedgerBalance> lockReceivables(List<String> numbers) {
        return numbers.isEmpty() ? List.of() : ledger.receivables(numbers, null, numbers.size(), true);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, LedgerBalance> lockByOrders(List<String> orderNos) {
        return confirmed(orderNos, true);
    }

    @Override
    public Map<String, LedgerBalance> confirmedByOrders(List<String> orderNos) {
        return confirmed(orderNos, false);
    }

    private Map<String, LedgerBalance> confirmed(List<String> orderNos, boolean lock) {
        return orderNos.isEmpty() ? Map.of() : ledger.confirmedOrders(orderNos, lock).stream()
                .collect(Collectors.toMap(LedgerBalance::orderNo, Function.identity()));
    }

    @Override
    public List<Long> orderedReceivableIds() {
        return ledger.orderedReceivableIds(null, null, 0);
    }

    @Override
    public List<LedgerBalance> receivablesByIds(List<Long> ids) {
        return ids.isEmpty() ? List.of() : orderedBalances(ids, ledger.receivablesByIds(ids));
    }

    @Override
    public List<Long> orderedPayableIds() {
        return ledger.orderedPayableIds(null, null, null, 0);
    }

    @Override
    public List<LedgerBalance> payablesByIds(List<Long> ids) {
        return ids.isEmpty() ? List.of() : orderedBalances(ids, ledger.payables(null, ids, false));
    }

    private List<LedgerBalance> orderedBalances(List<Long> ids, List<LedgerBalance> rows) {
        var balances = rows.stream().collect(Collectors.toMap(LedgerBalance::id, Function.identity()));
        if (!balances.keySet().containsAll(ids)) throw new IllegalStateException("账款快照不完整");
        return ids.stream().map(balances::get).toList();
    }

    @Override
    public List<CashPaymentCandidate> pendingCash(LocalDateTime since, CashPaymentCandidate after, int limit) {
        return ledger.pendingCash(since, after, limit);
    }

    @Override
    public List<LedgerTransaction> transactions(List<String> numbers, boolean lock) {
        return collectionTransactions(numbers, lock).stream().filter(LedgerTransaction::verified).toList();
    }

    @Override
    public List<LedgerTransaction> collectionTransactions(List<String> numbers, boolean lock) {
        return numbers.isEmpty() ? List.of() : ledger.transactions(numbers, lock);
    }

    @Override
    public List<LedgerHistoryLine> receipts(String no) {
        return ledger.receipts(no);
    }

    @Override
    public List<LedgerHistoryLine> payments(String no) {
        return ledger.payments(no);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void receive(List<LedgerPosting> postings) {
        if (postings.isEmpty()) return;
        postings.forEach(DatabaseFinanceLedgers::validatePosting);
        var manual = postings.stream().filter(post -> post.manual()).map(LedgerPosting::transactionNo).toList();
        if (!manual.isEmpty() && ledger.existingTransaction(manual)) {
            throw FinanceError.ONLINE_PAYMENT_CONFLICT.exception();
        }
        settleParts(postings);
        postings.forEach(this::postReceipt);
    }

    /** 老订单可能已按签收批次生成分批到期明细，金额不符时保留全单待核对。 */
    private void settleParts(List<LedgerPosting> postings) {
        var numbers = postings.stream().map(post -> post.balance().accountNo()).toList();
        var parts = ledger.lockParts(numbers);
        if (parts.isEmpty()) return;
        var byBill = parts.stream().collect(Collectors.groupingBy(LedgerPart::receivableNo));
        for (var post : postings) {
            var balance = post.balance();
            var lines = byBill.get(balance.accountNo());
            if (lines == null) continue;
            var total = lines.stream().map(LedgerPart::partAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            var paid = lines.stream().map(LedgerPart::paidAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (balance.amount().compareTo(total) != 0 || balance.paidAmount().compareTo(paid) != 0
                    || lines.stream().anyMatch(line -> line.partAmount().signum() <= 0 || line.paidAmount().signum() < 0
                    || line.partAmount().compareTo(line.paidAmount()) < 0
                    || (line.status() == LedgerStatus.PAID && line.partAmount().compareTo(line.paidAmount()) != 0))) {
                throw FinanceError.DUE_LINES_MISMATCH.exception();
            }
        }
        int open = (int) parts.stream().filter(line -> line.status() == LedgerStatus.OPEN).count();
        expect(ledger.settleParts(numbers, postings.getFirst().actorId()), open);
    }

    /** 自动核销和人工收付款共用，异常流水必须在更新账款或分摊前拦截。 */
    private static void validatePosting(LedgerPosting post) {
        FinanceAmounts.requirePositive(post.amount());
        if (!FinanceNumber.validExternalSerial(post.transactionNo())) {
            throw FinanceError.TRANSACTION_NUMBER_INVALID.exception();
        }
    }

    private void postReceipt(LedgerPosting post) {
        long id = ids.nextId();
        Long actor = post.actorId();
        String no = FinanceNumber.RECEIPT.generate(id);
        expect(ledger.receive(post), 1);
        expect(receipts.insert(new LedgerReceipt(id, no, post.balance().clubCode(), post.channel(),
                post.transactionNo(), post.amount(), BigDecimal.ZERO, post.receivedAt(), actor, actor)), 1);
        expect(allocations.insert(new LedgerAllocation(ids.nextId(), no, post.balance().accountNo(),
                post.amount(), actor, actor)), 1);
        if (!post.files().isEmpty()) {
            expect(ledger.receiptImages(images(no, actor, post.files(), null)), post.files().size());
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void pay(LedgerPosting post) {
        validatePosting(post);
        long id = ids.nextId();
        long actor = post.actorId();
        String no = FinanceNumber.SUPPLIER_PAYMENT.generate(id);
        expect(ledger.pay(post), 1);
        expect(payments.insert(new LedgerPayment(id, no, post.balance().accountNo(), post.balance().supplierCode(),
                post.amount(), post.transactionNo(), actor, post.receivedAt(), actor, actor)), 1);
        if (!post.files().isEmpty()) {
            expect(ledger.paymentImages(images(no, actor, post.files(), null)), post.files().size());
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void supplement(LedgerBalance balance, long actor, List<LedgerVoucherFile> files) {
        if (balance.lastPaymentNo() == null || files.isEmpty()) {
            throw FinanceError.SUPPLEMENT_PAYMENT_MISSING.exception();
        }
        expect(ledger.bumpVersion(balance, actor), 1);
        var images = images(balance.lastPaymentNo(), actor, files, LocalDateTime.now(ZoneOffset.UTC));
        expect(ledger.paymentImages(images), files.size());
    }

    private List<LedgerImage> images(String no, long actor, List<LedgerVoucherFile> files, LocalDateTime supplement) {
        return files.stream().map(file -> new LedgerImage(ids.nextId(), no, file.fileName(), file.fileRef(),
                actor, supplement)).toList();
    }

    private static void expect(int actual, int expected) {
        if (actual != expected) {
            throw FinanceError.LEDGER_PROOF_CONFLICT.exception();
        }
    }
}
