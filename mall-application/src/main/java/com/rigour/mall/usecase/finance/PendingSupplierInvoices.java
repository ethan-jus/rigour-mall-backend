package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceGroup;
import com.rigour.mall.finance.api.invoice.InvoiceQuery;
import com.rigour.mall.finance.api.invoice.InvoiceRow;
import com.rigour.mall.finance.api.invoice.PendingSupplierGroup;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.LedgerSupplier;
import com.rigour.mall.supply.api.LedgerSupplyReads;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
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
            var row = invoices.pendingSupplier(no);
            if (row != null) return views(actor, List.of(row)).getFirst();
        }
        throw FinanceError.INVOICE_UNAVAILABLE.exception();
    }

    /** 默认列表及业务页签在库内聚合与分页。仅旧账的税率需要批量查供应商，避免读取全部应付明细。 */
    List<InvoiceGroup> groups() {
        var groups = invoices.pendingSupplierGroups();
        var legacy = groups.stream().map(PendingSupplierGroup::legacySupplier).filter(Objects::nonNull).distinct().toList();
        var rates = new HashMap<String, String>();
        for (int start = 0; start < legacy.size(); start += BATCH) {
            supply.suppliers(legacy.subList(start, Math.min(start + BATCH, legacy.size())))
                    .forEach(s -> rates.put(s.supplierCode(), s.taxRate()));
        }
        return groups.stream().map(g -> new InvoiceGroup(BUSINESS,
                g.legacySupplier() == null ? g.taxRate() : rates.get(g.legacySupplier()), g.count(), g.amount())).toList();
    }

    /** 只补齐本批待收进项。商户申请已在数据库完成筛选，按原序合并后才计数和截取页面。 */
    List<InvoiceView> merge(Actor actor, InvoiceQuery query, List<InvoiceRow> batch, List<InvoiceView> merchants) {
        var bills = batch.stream().filter(row -> row.payableNo() != null).toList();
        if (bills.isEmpty()) return merchants;
        var suppliers = views(actor, bills).iterator();
        var orders = merchants.iterator();
        var result = new ArrayList<InvoiceView>(batch.size());
        String keyword = query.keyword() == null ? null : query.keyword().toLowerCase(Locale.ROOT);
        for (var candidate : batch) {
            if (candidate.payableNo() == null) {
                result.add(orders.next());
                continue;
            }
            var row = suppliers.next();
            if (query.invoiceType() != null && !query.invoiceType().equals(row.invoiceType())) continue;
            // 申请方缺名称时会回退到供应商编码，该展示值不能作为名称命中。
            if (keyword != null && !contains(row.payableNo(), keyword) && !contains(row.title(), keyword)
                    && (Objects.equals(candidate.applicant(), row.applicant()) || !contains(row.applicant(), keyword))) continue;
            result.add(row);
        }
        return result;
    }

    private boolean contains(String value, String key) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(key);
    }

    private List<InvoiceView> views(Actor actor, List<InvoiceRow> rows) {
        var options = dictionaries.options(List.of("invoice_type", "finance_invoice_type"));
        var codes = rows.stream().map(InvoiceRow::applicant).distinct().toList();
        var suppliers = supply.suppliers(codes).stream().collect(Collectors.toMap(LedgerSupplier::supplierCode, s -> s));
        boolean canIssue = InvoicePolicy.allowed(actor, "invoicePending")
                && InvoicePolicy.allowed(actor, "invoicePending.issue");
        return rows.stream().map(p -> {
            var supplier = suppliers.get(p.applicant());
            String title = supplier == null ? null : supplier.name();
            String applicant = supplier == null ? p.applicant()
                    : InvoicePolicy.nameOr(supplier.shortName(), InvoicePolicy.nameOr(title, p.applicant()));
            String rate = p.termsRecorded() ? p.taxRate() : supplier == null ? null : supplier.taxRate();
            String raw = p.termsRecorded() ? p.invoiceType() : supplier == null ? null : supplier.invoiceType();
            boolean hasType = raw != null && !raw.isBlank();
            String type = hasType ? InvoicePolicy.supplierTypeIfMapped(raw, options) : null;
            boolean issue = canIssue && !p.payableClosed() && supplier != null && (!hasType || type != null);
            return new InvoiceView(p.payableNo(), null, BUSINESS, applicant, p.payableNo(), title, null, null,
                    p.totalAmount(), type, rate, InvoiceStatus.PENDING, null, null, p.version(), false, List.of(),
                    issue ? List.of("invoicePending.issue") : List.of(), List.of());
        }).toList();
    }
}
