package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceGroup;
import com.rigour.mall.finance.api.invoice.InvoiceQuery;
import com.rigour.mall.finance.api.invoice.PendingSupplierGroup;
import com.rigour.mall.finance.api.invoice.PendingSupplierInvoice;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.LedgerSupplier;
import com.rigour.mall.supply.api.LedgerSupplyReads;
import com.rigour.mall.usecase.dictionary.DictOption;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** 从应付事实和供应商公开档案还原待收进项，复用首次登记时的条件快照与票种映射。 */
@Service
class PendingSupplierInvoices {
    private static final int BATCH = 500;
    private static final String BUSINESS = "SUPPLIER_PAYABLE";
    private final FinanceInvoices invoices;
    private final LedgerSupplyReads supply;
    private final SystemDictionaries dictionaries;

    PendingSupplierInvoices(FinanceInvoices invoices, LedgerSupplyReads supply, SystemDictionaries dictionaries) {
        this.invoices = invoices;
        this.supply = supply;
        this.dictionaries = dictionaries;
    }

    InvoiceView detail(Actor actor, String no) {
        if (InvoicePolicy.allowed(actor, "invoicePending") && no != null && !no.isBlank()) {
            var rows = invoices.pendingSuppliers(no, null, 0, 1);
            if (!rows.isEmpty()) return views(actor, rows, options()).getFirst();
        }
        throw FinanceError.INVOICE_UNAVAILABLE.exception();
    }

    /** 默认列表及业务页签在库内聚合与分页。仅旧账的税率需要批量查供应商，避免读取全部应付明细。 */
    List<InvoiceGroup> page(Actor actor, InvoiceQuery query, long skip, int limit, Consumer<InvoiceView> append) {
        if (query.keyword() != null || query.invoiceType() != null) return scan(actor, query, skip, limit, append);
        var groups = invoices.pendingSupplierGroups();
        var legacy = groups.stream().map(PendingSupplierGroup::legacySupplier).filter(Objects::nonNull).distinct().toList();
        var rates = new HashMap<String, String>();
        for (int start = 0; start < legacy.size(); start += BATCH) {
            supply.suppliers(legacy.subList(start, Math.min(start + BATCH, legacy.size())))
                    .forEach(s -> rates.put(s.supplierCode(), s.taxRate()));
        }
        if (limit > 0 && skip < groups.stream().mapToLong(PendingSupplierGroup::count).sum()) {
            var rows = invoices.pendingSuppliers(null, null, skip, limit);
            views(actor, rows, options()).forEach(append);
        }
        return groups.stream().map(g -> new InvoiceGroup(BUSINESS,
                g.legacySupplier() == null ? g.taxRate() : rates.get(g.legacySupplier()), g.count(), g.amount())).toList();
    }

    /** 没有申请时间的应付排在商户申请之后。按主键分批关联供应商，分组、分页和导出共用同一筛选结果。 */
    List<InvoiceGroup> scan(Actor actor, InvoiceQuery query, long skip, long limit, Consumer<InvoiceView> append) {
        var batch = invoices.pendingSuppliers(null, null, 0, BATCH);
        if (batch.isEmpty()) return List.of();
        var options = options();
        var totals = new HashMap<String, InvoiceGroup>();
        String keyword = query.keyword() == null ? null : query.keyword().toLowerCase(Locale.ROOT);
        long offset = 0;
        while (true) {
            var rows = views(actor, batch, options);
            for (int i = 0; i < rows.size(); i++) {
                var row = rows.get(i);
                if (query.invoiceType() != null && !query.invoiceType().equals(row.invoiceType())) continue;
                if (keyword != null && !contains(row.payableNo(), keyword)
                        && !contains(batch.get(i).supplierCode(), keyword)
                        && !contains(row.applicant(), keyword) && !contains(row.title(), keyword)) continue;
                var group = new InvoiceGroup(BUSINESS, row.taxRate(), 1, row.totalAmount());
                totals.merge(row.taxRate(), group, (a, b) -> new InvoiceGroup(BUSINESS, a.taxRate(),
                        a.count() + b.count(), a.amount().add(b.amount())));
                if (offset >= skip && offset - skip < limit) append.accept(row);
                offset++;
            }
            if (batch.size() < BATCH) return List.copyOf(totals.values());
            batch = invoices.pendingSuppliers(null, batch.getLast().id(), 0, BATCH);
        }
    }

    private boolean contains(String value, String key) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(key);
    }

    private Map<String, List<DictOption>> options() {
        return dictionaries.options(List.of("invoice_type", "finance_invoice_type"));
    }

    private List<InvoiceView> views(Actor actor, List<PendingSupplierInvoice> rows, Map<String, List<DictOption>> options) {
        if (rows.isEmpty()) return List.of();
        var codes = rows.stream().map(PendingSupplierInvoice::supplierCode).distinct().toList();
        var suppliers = supply.suppliers(codes).stream().collect(Collectors.toMap(LedgerSupplier::supplierCode, s -> s));
        boolean canIssue = List.of("invoicePending", "invoicePending.issue", "payables", "payables.invoice")
                .stream().allMatch(code -> InvoicePolicy.allowed(actor, code));
        return rows.stream().map(p -> {
            var supplier = suppliers.get(p.supplierCode());
            String title = supplier == null ? null : supplier.name();
            String applicant = supplier == null ? p.supplierCode()
                    : supplier.shortName() == null || supplier.shortName().isBlank() ? title : supplier.shortName();
            String rate = p.termsRecorded() ? p.taxRate() : supplier == null ? null : supplier.taxRate();
            String raw = p.termsRecorded() ? p.invoiceType() : supplier == null ? null : supplier.invoiceType();
            boolean hasType = raw != null && !raw.isBlank();
            String type = hasType ? InvoicePolicy.supplierTypeIfMapped(raw, options) : null;
            boolean issue = canIssue && !p.closed() && supplier != null && (!hasType || type != null);
            return new InvoiceView(p.payableNo(), null, BUSINESS, applicant, p.payableNo(), title, null, null,
                    p.amount(), type, rate, InvoiceStatus.PENDING, null, null, p.version(), false, List.of(),
                    issue ? List.of("invoicePending.issue") : List.of(), List.of());
        }).toList();
    }
}
