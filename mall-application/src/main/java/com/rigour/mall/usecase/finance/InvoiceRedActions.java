package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAttachment;
import com.rigour.mall.finance.api.invoice.InvoiceMutation;
import com.rigour.mall.finance.api.invoice.InvoiceReversals;
import com.rigour.mall.finance.api.invoice.InvoiceSource;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.trade.AdminOrderIdempotency;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/** 财务线下开具红票。原件、红冲分摊和回执在同一业务事务中登记。 */
@Service
public class InvoiceRedActions {
    private final FinanceFiles files;
    private final FinanceInvoices invoices;
    private final InvoiceReversals reversals;
    private final InvoiceReversalReceipts receipts;
    private final InvoiceEligibility eligibility;
    private final AdminOrderIdempotency retries;
    private final StaffPlatform staff;
    private final TransactionTemplate tx;

    InvoiceRedActions(FinanceFiles files, FinanceInvoices invoices, InvoiceReversals reversals,
                      InvoiceReversalReceipts receipts, InvoiceEligibility eligibility, AdminOrderIdempotency retries,
                      StaffPlatform staff, PlatformTransactionManager transactions) {
        this.files = files;
        this.invoices = invoices;
        this.reversals = reversals;
        this.receipts = receipts;
        this.eligibility = eligibility;
        this.retries = retries;
        this.staff = staff;
        tx = new TransactionTemplate(transactions);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public InvoiceMutation register(Actor actor, String no, String key, long version, String printedNo, String receiptNo,
                                    String reason, String amount, String issuedOn, MultipartFile file) {
        InvoicePolicy.require(actor, "invoiceDone.reverse");
        var note = InvoicePolicy.clean(reason, 300, "reason", "红冲原因");
        var number = InvoicePolicy.clean(receiptNo, 64, "invoiceNo", "红字发票号码");
        var upload = InvoiceCommands.checkUpload("INV_RED", file, version, number, issuedOn);
        if (note == null || number == null || number.equalsIgnoreCase(printedNo) || printedNo == null
                || amount == null || !amount.matches("[0-9]{1,16}([.][0-9]{1,2})?")
                || upload.issuedAt() == null || new BigDecimal(amount).signum() <= 0) {
            throw FinanceError.RED_RECEIPT_INVALID.exception();
        }
        var value = new BigDecimal(amount).setScale(2);
        long operator = actor.access().id();
        var request = List.of(no, upload, value, note, printedNo);
        var replay = tx.execute(status -> {
            status.setRollbackOnly();
            return retries.replay(operator, "INV_RED", key, request, InvoiceMutation.class);
        });
        if (replay != null) return replay;
        var row = invoices.find(no);
        if (row == null || row.payableNo() != null || row.status() != InvoiceStatus.ISSUED
                || !printedNo.equals(row.printedNo()) || row.version() != version || value.compareTo(row.totalAmount()) > 0) {
            throw FinanceError.RED_RECEIPT_CONFLICT.exception();
        }
        var order = InvoiceEligibility.requireSingleLink(row, invoices.allocations(List.of(no)));
        var receipt = new InvoiceReversals.Receipt(number, no, order.orderNo(), row.invoiceNo(), printedNo,
                version, value, upload.issuedAt());
        String ref = files.upload("invoice", file);
        var attached = new AtomicBoolean();
        boolean committed = false;
        try {
            var result = tx.execute(status -> retries.run(operator, "INV_RED", key, request, InvoiceMutation.class, () -> {
                var red = receipts.accept(actor, receipt);
                if (!red.created()) throw FinanceError.RED_RECEIPT_CONFLICT.exception();
                var source = new InvoiceSource(red.redNo(), number, upload.issuedAt().atStartOfDay().minusHours(8),
                        upload.fileName(), ref, Math.toIntExact(file.getSize()));
                reversals.registerFile(red.redNo(), note, upload.digest(), source, operator);
                staff.record(actor, "财务管理", "登记红字发票", no, true);
                attached.set(true);
                return new InvoiceMutation(no);
            }));
            committed = true;
            return result;
        } finally {
            if (!committed || !attached.get()) files.discard(ref);
        }
    }

    public InvoiceMutation reopen(Actor actor, String redNo, String restoreRequestNo,
                                  Long restoreVersion, String restoreAmount) {
        InvoicePolicy.require(actor, "invoiceDone.reopen");
        if (restoreAmount != null && !restoreAmount.matches("[0-9]{1,16}([.][0-9]{1,2})?")) {
            throw FinanceError.RED_RECEIPT_INVALID.field("restoreAmount");
        }
        var amount = restoreAmount == null ? null : new BigDecimal(restoreAmount);
        return new InvoiceMutation(receipts.reopen(actor, reversals.receipt(redNo),
                restoreRequestNo, restoreVersion, amount));
    }

    private static boolean candidate(InvoiceReversals.History row) {
        boolean cancelled = row.reopenedRequestNo() != null && "CANCELLED".equals(row.reopenedStatus())
                && row.reopenedVersion() != null && row.reopenedVersion() > 0;
        return row.latest() && (row.reopenedRequestNo() == null || cancelled)
                && row.totalAmount().compareTo(row.credited()) == 0;
    }

    @Transactional(readOnly = true)
    public List<InvoiceRedView> history(Actor actor, String keyword, int page) {
        InvoicePolicy.require(actor, "invoiceDone");
        if (!InvoicePolicy.allowed(actor, "invoiceDone.preview") && !InvoicePolicy.allowed(actor, "invoiceDone.reverse")
                && !InvoicePolicy.allowed(actor, "invoiceDone.reopen")) {
            throw FinanceError.INVOICE_FORBIDDEN.exception();
        }
        if (page < 1) throw FinanceError.RED_RECEIPT_INVALID.exception();
        var rows = reversals.history(InvoicePolicy.clean(keyword, 100, "keyword", "单号"), null, (page - 1L) * 20, 20);
        var decisions = eligibility.previewReopen(rows.stream().filter(InvoiceRedActions::candidate)
                .map(InvoiceReversals.History::orderNo).distinct().toList());
        return rows.stream().map(r -> {
            var d = candidate(r) ? decisions.get(r.orderNo()) : null;
            boolean zero = d != null && (d.error() == FinanceError.INVOICE_BLOCK_FULL_REFUND
                    || d.error() == FinanceError.INVOICE_BLOCK_CREDIT_ADJUSTED);
            var amount = d != null && d.error() == null ? d.amount().min(r.totalAmount()) : null;
            return new InvoiceRedView(r.requestNo(), r.orderNo(), r.printedNo(), r.redNo(), r.receiptNo(),
                    r.issuedOn(), r.amount(), r.totalAmount(), r.credited(), r.creditedThroughReceipt(),
                    r.reason(), r.hasFile(), r.reopenedRequestNo(),
                    r.reopenedStatus(), r.reopenedVersion(), r.latest(), amount, zero);
        }).toList();
    }

    public InvoiceAttachment file(Actor actor, String redNo, boolean original) {
        InvoicePolicy.require(actor, "invoiceDone.preview");
        var receipt = reversals.receipt(redNo);
        if (receipt == null) throw FinanceError.INVOICE_UNAVAILABLE.exception();
        return invoices.files(original ? receipt.blueNo() : redNo).stream().filter(InvoiceAttachment::current)
                .findFirst().orElseThrow(() -> FinanceError.INVOICE_ORIGINAL_MISSING.exception());
    }
}
