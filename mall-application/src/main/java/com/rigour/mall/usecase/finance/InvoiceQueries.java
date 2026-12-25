package com.rigour.mall.usecase.finance;

import com.rigour.mall.customer.api.OrderClubReads;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.InvoiceAttachment;
import com.rigour.mall.finance.api.invoice.InvoiceGroup;
import com.rigour.mall.finance.api.invoice.InvoiceQuery;
import com.rigour.mall.finance.api.invoice.InvoiceRow;
import com.rigour.mall.identity.api.OrderIdentityReads;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.LedgerSupplyReads;
import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 财务页签按业务分类计数，明细、金额和税率按所选业务过滤。列表不签发原件地址。 */
@Service
public class InvoiceQueries {
    private static final Logger LOG = LoggerFactory.getLogger(InvoiceQueries.class);
    private final FinanceInvoices invoices;
    private final FinanceLedgers ledgers;
    private final FinanceFiles files;
    private final OrderClubReads clubs;
    private final OrderIdentityReads buyers;
    private final StaffPlatform staff;
    private final LedgerSupplyReads supply;
    private final PendingSupplierInvoices pending;

    InvoiceQueries(FinanceInvoices invoices, FinanceFiles files, OrderClubReads clubs,
                   OrderIdentityReads buyers, StaffPlatform staff, LedgerSupplyReads supply,
                   PendingSupplierInvoices pending, FinanceLedgers ledgers) {
        this.invoices = invoices;
        this.ledgers = ledgers;
        this.files = files;
        this.clubs = clubs;
        this.buyers = buyers;
        this.staff = staff;
        this.supply = supply;
        this.pending = pending;
    }

    @Transactional(readOnly = true)
    public InvoicePage page(Actor actor, InvoiceStatus status, String keyword, String business,
                            String invoiceType, int page, int size) {
        InvoicePolicy.require(actor, InvoicePolicy.menu(status));
        var query = InvoicePolicy.filter(status, keyword, business, invoiceType);
        if (page < 1) throw FinanceError.PAGE_INVALID.field("page");
        if (size < 1 || size > 100) throw FinanceError.PAGE_SIZE_INVALID.field("size");
        // 在同一读快照一次按业务和税率分组，保留其他页签笔数，列表总数仍匹配全部筛选条件。
        var base = new InvoiceQuery(query.status(), query.keyword(), null, query.invoiceType());
        var groups = new ArrayList<>(invoices.groups(base));
        long recorded = groups.stream().filter(g -> query.businessType() == null || query.businessType().equals(g.businessType()))
                .mapToLong(InvoiceGroup::count).sum();
        long offset = (page - 1L) * size;
        var rows = new ArrayList<InvoiceView>();
        if (offset < recorded) rows.addAll(views(actor, invoices.page(query, offset, size), false));
        if (status == InvoiceStatus.PENDING) {
            int remaining = "MERCHANT_ORDER".equals(query.businessType()) ? 0 : size - rows.size();
            groups.addAll(pending.page(actor, base, Math.max(0, offset - recorded), remaining, rows::add));
        }
        var stats = summarize(groups, query.businessType());
        long count = query.businessType() == null ? stats.orderCount() + stats.supplierCount()
                : "MERCHANT_ORDER".equals(query.businessType()) ? stats.orderCount() : stats.supplierCount();
        LOG.info("查询开票台账 员工={} 状态={} 业务={} 票种={} 有关键词={} 页码={} 页长={} 总数={} 返回={} 合计={}",
                actor.access().id(), status, query.businessType(), query.invoiceType(), query.keyword() != null,
                page, size, count, rows.size(), stats.totalAmount());
        return new InvoicePage(rows, count, page, size, stats);
    }

    public InvoiceQuery exportQuery(Actor actor, InvoiceStatus status, String keyword, String business, String type) {
        InvoicePolicy.require(actor, InvoicePolicy.menu(status) + ".export");
        return InvoicePolicy.filter(status, keyword, business, type);
    }

    /** 所有批次共享同一只读快照，期间新增、撤销或登记都不会使后续页偏移。返回后才写 HTTP。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public long exportRows(Actor actor, InvoiceQuery query, Consumer<InvoiceView> append) {
        InvoicePolicy.require(actor, InvoicePolicy.menu(query.status()) + ".export");
        int size = 500;
        long count = 0;
        while (true) {
            var rows = views(actor, invoices.page(query, count, size), false);
            rows.forEach(append);
            count += rows.size();
            if (rows.size() < size) break;
        }
        if (query.status() == InvoiceStatus.PENDING && !"MERCHANT_ORDER".equals(query.businessType())) {
            count += pending.scan(actor, query, 0, Long.MAX_VALUE, append).stream().mapToLong(InvoiceGroup::count).sum();
        }
        return count;
    }

    public void exported(Actor actor, InvoiceQuery query, long count) {
        staff.record(actor, "财务管理", "导出发票", query.status() + " 共 " + count + " 条", true);
        LOG.info("导出发票 员工={} 状态={} 业务={} 票种={} 条数={}", actor.access().id(), query.status(),
                query.businessType(), query.invoiceType(), count);
    }

    static InvoiceStats summarize(List<InvoiceGroup> groups, String business) {
        long orders = 0;
        long suppliers = 0;
        BigDecimal amount = BigDecimal.ZERO;
        Map<String, Long> rates = new TreeMap<>();
        for (var row : groups) {
            if ("MERCHANT_ORDER".equals(row.businessType())) {
                orders += row.count();
            } else if ("SUPPLIER_PAYABLE".equals(row.businessType())) {
                suppliers += row.count();
            }
            if (business != null && !business.equals(row.businessType())) {
                continue;
            }
            amount = amount.add(row.amount());
            rates.merge(TaxRateCount.display(row.taxRate()), row.count(), Long::sum);
        }
        var taxes = rates.entrySet().stream().map(e -> new TaxRateCount(e.getKey(), e.getValue())).toList();
        return new InvoiceStats(orders, suppliers, amount, taxes);
    }

    @Transactional(readOnly = true)
    public InvoiceView detail(Actor actor, String requestNo) {
        var row = invoices.find(requestNo);
        var result = row == null ? pending.detail(actor, requestNo)
                : views(actor, List.of(visible(actor, row)), true).getFirst();
        LOG.info("开票详情 员工={} 业务编号={} 状态={} 关联订单数={} 原件版本数={}", actor.access().id(),
                requestNo, result.status(), result.orderNos().size(), result.files().size());
        return result;
    }

    public InvoiceAttachment original(Actor actor, String requestNo, int versionNo) {
        InvoicePolicy.require(actor, "invoiceDone.preview");
        var row = visible(actor, invoices.find(requestNo));
        var original = invoices.files(row.invoiceNo()).stream().filter(f -> f.versionNo() == versionNo)
                .findFirst().orElseThrow(() -> FinanceError.INVOICE_VERSION_NOT_FOUND.exception());
        staff.record(actor, "财务管理", "读取发票原件", requestNo + " 版本 " + versionNo, true);
        LOG.info("读取发票原件 员工={} 申请={} 版本={} 当前版本={}", actor.access().id(), requestNo, versionNo, original.current());
        return original;
    }

    private InvoiceRow visible(Actor actor, InvoiceRow row) {
        if (row == null || !InvoicePolicy.allowed(actor, InvoicePolicy.menu(row.status()))) {
            throw FinanceError.INVOICE_UNAVAILABLE.exception();
        }
        return row;
    }

    private List<InvoiceView> views(Actor actor, List<InvoiceRow> rows, boolean detail) {
        var merchant = rows.stream().filter(r -> r.payableNo() == null).toList();
        var reversed = new java.util.HashSet<>(invoices.reversedNumbers(merchant.stream()
                .map(InvoiceRow::invoiceNo).filter(java.util.Objects::nonNull).toList()));
        var byRequest = invoices.allocations(merchant.stream().map(InvoiceRow::requestNo).toList()).stream()
                .collect(Collectors.groupingBy(InvoiceAllocation::requestNo,
                        Collectors.mapping(InvoiceAllocation::orderNo, Collectors.toList())));
        // 按页批量核对。历史支付成功不能替代有效应收，正式登记时仍须锁定并核对全部条件。
        var pendingOrders = merchant.stream().filter(r -> r.status() == InvoiceStatus.PENDING)
                .map(r -> byRequest.getOrDefault(r.requestNo(), List.of()))
                .filter(numbers -> numbers.size() == 1 && InvoiceEligibility.validOrderNo(numbers.getFirst()))
                .map(List::getFirst).distinct().toList();
        var confirmed = pendingOrders.isEmpty() || !InvoicePolicy.allowed(actor, "invoicePending.issue")
                ? java.util.Set.<String>of() : ledgers.confirmedByOrders(pendingOrders).keySet();
        // 俱乐部和个人的编号可能相同。按申请主体分别批量查询，缺名称时保留业务编号。
        var clubCodes = merchant.stream().filter(r -> r.clubCode() != null).map(InvoiceRow::applicant).distinct().toList();
        var userNos = merchant.stream().filter(r -> r.clubCode() == null).map(InvoiceRow::applicant).distinct().toList();
        Map<String, String> clubNames = new HashMap<>();
        Map<String, String> buyerNames = new HashMap<>();
        if (!clubCodes.isEmpty()) {
            clubs.clubs(clubCodes).forEach(c -> clubNames.put(c.clubCode(), c.name()));
        }
        if (!userNos.isEmpty()) {
            buyers.buyers(userNos).forEach(b -> buyerNames.put(b.userNo(), b.displayName()));
        }
        // 申请方使用供应商档案简称，票面抬头始终保留登记时的快照。
        var supplierCodes = rows.stream().filter(r -> r.payableNo() != null)
                .map(InvoiceRow::applicant).distinct().toList();
        Map<String, String> suppliers = new HashMap<>();
        if (!supplierCodes.isEmpty()) {
            supply.suppliers(supplierCodes).forEach(s -> suppliers.put(s.supplierCode(),
                    InvoicePolicy.nameOr(s.shortName(), s.name())));
        }
        var result = new ArrayList<InvoiceView>();
        for (var r : rows) {
            var numbers = byRequest.getOrDefault(r.requestNo(), List.of());
            boolean single = r.payableNo() != null || numbers.size() == 1 && InvoiceEligibility.validOrderNo(numbers.getFirst());
            var actions = (r.status() == InvoiceStatus.PENDING
                    ? List.of("invoicePending.edit", "invoicePending.delete", "invoicePending.issue")
                    : List.of("invoiceDone.preview", "invoiceDone.replace", "invoiceDone.reverse")).stream()
                    .filter(code -> !"invoiceDone.reverse".equals(code) || r.payableNo() == null && r.hasFile()
                            && r.printedNo() != null && !r.printedNo().isBlank() && r.issuedAt() != null)
                    .filter(code -> !"invoiceDone.replace".equals(code) || !reversed.contains(r.invoiceNo()))
                    .filter(code -> single || "invoicePending.delete".equals(code) || "invoiceDone.preview".equals(code))
                    .filter(code -> !"invoicePending.issue".equals(code) || r.payableNo() != null
                            || confirmed.contains(numbers.getFirst()))
                    .filter(code -> !r.payableClosed() || !"invoiceDone.replace".equals(code))
                    .filter(code -> InvoicePolicy.allowed(actor, code)).toList();
            var history = detail && actions.contains("invoiceDone.preview")
                    ? fileHistory(r.invoiceNo()) : List.<InvoiceFileView>of();
            String applicant = r.payableNo() == null
                    ? (r.clubCode() == null ? buyerNames : clubNames).get(r.applicant())
                    : InvoicePolicy.nameOr(suppliers.get(r.applicant()), r.title());
            result.add(new InvoiceView(r.requestNo(), r.createdAt().toInstant(ZoneOffset.UTC), r.businessType(),
                    InvoicePolicy.nameOr(applicant, r.applicant()), r.payableNo(), r.title(), r.taxNo(), r.receiveEmail(),
                    r.totalAmount(), r.invoiceType(), r.taxRate(),
                    r.status(), r.printedNo(), r.issuedAt() == null ? null : r.issuedAt().toInstant(ZoneOffset.UTC),
                    r.version(), r.hasFile(), numbers, actions, history));
        }
        return result;
    }

    /** 只有具备原件预览权的详情请求才调用。按版本行的创建人取名，换件人不覆盖历史上传人。 */
    private List<InvoiceFileView> fileHistory(String invoiceNo) {
        var versions = invoices.files(invoiceNo);
        var ids = versions.stream().map(InvoiceAttachment::uploadedBy)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        var names = ids.isEmpty() ? Map.<Long, String>of() : staff.displayNames(ids);
        return versions.stream()
                .map(f -> new InvoiceFileView(f.versionNo(), f.fileName(), files.url(f.fileRef()),
                        f.uploadedAt().toInstant(ZoneOffset.UTC), f.printedNo(),
                        f.issuedAt() == null ? null : f.issuedAt().toInstant(ZoneOffset.UTC),
                        f.uploadedBy() == null ? null : names.get(f.uploadedBy()), f.current()))
                .toList();
    }
}
