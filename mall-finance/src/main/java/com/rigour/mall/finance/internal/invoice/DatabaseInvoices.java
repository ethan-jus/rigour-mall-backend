package com.rigour.mall.finance.internal.invoice;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.InvoiceAttachment;
import com.rigour.mall.finance.api.invoice.InvoiceGroup;
import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.finance.api.invoice.InvoiceQuery;
import com.rigour.mall.finance.api.invoice.InvoiceReservation;
import com.rigour.mall.finance.api.invoice.InvoiceRow;
import com.rigour.mall.finance.api.invoice.InvoiceSource;
import com.rigour.mall.finance.api.invoice.PendingSupplierGroup;
import com.rigour.mall.finance.api.invoice.PendingSupplierInvoice;
import com.rigour.mall.finance.internal.FinanceAmounts;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 同一事务登记申请、发票、订单分摊、原件及操作事件。 */
@Service
public class DatabaseInvoices implements FinanceInvoices {
    private final InvoiceMapper mapper;
    private final InvoiceDocumentMapper documents;
    private final InvoiceFileMapper files;
    private final InvoiceEventMapper events;
    private final IdGenerator ids;

    DatabaseInvoices(InvoiceMapper mapper, InvoiceDocumentMapper documents, InvoiceFileMapper files,
                     InvoiceEventMapper events, IdGenerator ids) {
        this.mapper = mapper;
        this.documents = documents;
        this.files = files;
        this.events = events;
        this.ids = ids;
    }

    public List<InvoiceRow> page(InvoiceQuery query, long offset, int size) {
        return mapper.rows(query, null, offset, size);
    }

    public List<InvoiceGroup> groups(InvoiceQuery query) {
        return mapper.groups(query);
    }

    public List<PendingSupplierInvoice> pendingSuppliers(String payableNo, Long before, long offset, int limit) {
        return mapper.pendingSuppliers(payableNo, before, offset, limit);
    }

    public List<PendingSupplierGroup> pendingSupplierGroups() {
        return mapper.pendingSupplierGroups();
    }

    public InvoiceRow find(String no) {
        var rows = mapper.rows(null, no, 0, 2);
        if (rows.size() > 1) throw FinanceError.INVOICE_MULTIPLE_ACTIVE.exception();
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<InvoiceAllocation> allocations(List<String> requests) {
        return requests.isEmpty() ? List.of() : mapper.allocations(requests);
    }

    public List<InvoiceAttachment> files(String invoiceNo) {
        return invoiceNo == null ? List.of() : mapper.files(invoiceNo);
    }

    public List<InvoiceReservation> reserved(List<String> orderNos, String excluding) {
        return mapper.reserved(orderNos, excluding);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(String no, long version) {
        if (!Long.valueOf(version).equals(mapper.lock(no))) throw stale();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void apply(String no, String userNo, String clubCode, InvoiceProfile p, List<InvoiceAllocation> items, long actor) {
        FinanceNumber.INVOICE_REQUEST.requireGenerated(no);
        BigDecimal total = FinanceAmounts.invoiceTotal(no, items);
        changed(mapper.insert(new InvoiceRequestRow(ids.nextId(), no, userNo, clubCode, p.title(), p.taxNo(),
                p.receiveEmail(), p.invoiceType(), p.taxRate(), total, "PENDING", actor, actor)));
        allocate(items, actor, null);
        event(no, actor, "SUBMIT", "用户申请开票");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void revise(InvoiceRow row, InvoiceProfile profile, long actor) {
        singleOrder(row, allocations(List.of(row.requestNo())));
        changed(mapper.updateRequest(row, profile, actor, "PENDING"));
        event(row.requestNo(), actor, "RESUBMIT", "核对开票资料");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void cancel(InvoiceRow row, long actor) {
        changed(mapper.updateRequest(row, null, actor, "CANCELLED"));
        event(row.requestNo(), actor, "CANCEL", "撤销申请并释放开票金额");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void issue(InvoiceRow row, List<InvoiceAllocation> items, InvoiceSource source, long actor) {
        if (row.status() != InvoiceStatus.PENDING || row.invoiceNo() != null) throw stale();
        checkNumber(source);
        verifyOrder(row, items);
        changed(mapper.updateRequest(row, null, actor, "ISSUED"));
        changed(documents.insert(new InvoiceDocumentRow(ids.nextId(), row.requestNo(), source.invoiceNo(),
                row.totalAmount(), source.issuedAt(), actor, actor)));
        allocate(items, actor, source.invoiceNo());
        attach(source, actor);
        event(row.requestNo(), actor, "ISSUE", "登记已开票及原件");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void verifyDocumentOrder(InvoiceRow row, String orderNo) {
        if (!singleOrder(row, mapper.documentOrders(row.invoiceNo())).equals(orderNo)) {
            throw FinanceError.INVOICE_ORDER_LINK_INVALID.exception();
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void replace(InvoiceRow row, InvoiceSource source, long actor) {
        if (!source.invoiceNo().equals(row.invoiceNo())) throw stale();
        if (row.payableNo() == null) {
            verifyDocumentOrder(row, singleOrder(row, allocations(List.of(row.requestNo()))));
            changed(mapper.updateRequest(row, null, actor, "ISSUED"));
            changed(mapper.documentDate(source, actor));
            event(row.requestNo(), actor, "ISSUE", "更换原件并保留历史版本");
        } else {
            changed(mapper.touchPayable(row.payableNo(), row.version(), actor));
            changed(mapper.supplierFile(row.payableNo(), source, actor));
        }
        attach(source, actor);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void supplier(String no, long version, InvoiceProfile profile, InvoiceSource source, long actor) {
        checkNumber(source);
        changed(mapper.touchPayable(no, version, actor));
        changed(mapper.supplier(no, ids.nextId(), profile, source, actor));
        attach(source, actor);
    }

    /** 不允许在出票或更正时将订单换成另一笔相同金额的订单。调用方已锁定申请主单。 */
    private void verifyOrder(InvoiceRow row, List<InvoiceAllocation> items) {
        String original = singleOrder(row, allocations(List.of(row.requestNo())));
        if (!original.equals(singleOrder(row, items))) {
            throw FinanceError.INVOICE_ORDER_LINK_INVALID.exception();
        }
    }

    private static String singleOrder(InvoiceRow row, List<InvoiceAllocation> items) {
        if (items.size() != 1) throw FinanceError.INVOICE_ORDER_LINK_INVALID.exception();
        if (FinanceAmounts.invoiceTotal(row.requestNo(), items).compareTo(row.totalAmount()) != 0) {
            throw FinanceError.INVOICE_ALLOCATION_MISMATCH.exception();
        }
        return items.getFirst().orderNo();
    }

    private void checkNumber(InvoiceSource source) {
        FinanceNumber.INVOICE.requireGenerated(source.invoiceNo());
        if (mapper.existsNumber(source.invoiceNo())) {
            throw FinanceError.INVOICE_NUMBER_EXISTS.exception();
        }
    }

    private void allocate(List<InvoiceAllocation> items, long actor, String invoice) {
        var rows = items.stream().map(a -> new AllocationRow(ids.nextId(), a.requestNo(), a.orderNo(), a.amount())).toList();
        if (rows.isEmpty() || mapper.allocate(rows, actor, invoice) != rows.size()) throw stale();
    }

    private void attach(InvoiceSource source, long actor) {
        var previous = files(source.invoiceNo());
        int next = previous.isEmpty() ? 1 : previous.getFirst().versionNo() + 1;
        if (!previous.isEmpty()) changed(mapper.retire(source.invoiceNo(), actor));
        changed(files.insert(new InvoiceFileRow(ids.nextId(), source.invoiceNo(), next, source.fileName(),
                source.printedNo(), source.issuedAt(), source.fileRef(), source.fileSize(), 1, actor, actor)));
    }

    private void event(String no, long actor, String type, String note) {
        changed(events.insert(new InvoiceEventRow(ids.nextId(), no, type, "SUBMIT".equals(type) ? null : actor, note, actor, actor)));
    }

    private static BizException stale() {
        return FinanceError.INVOICE_VERSION_CHANGED.exception();
    }

    private static void changed(int count) {
        if (count != 1) throw stale();
    }
}
