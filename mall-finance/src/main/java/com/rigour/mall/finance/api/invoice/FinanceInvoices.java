package com.rigour.mall.finance.api.invoice;

import java.util.List;

/** 财务域进销项台账。应用层验证用户、订单归属与权限，写入必须处于同一事务。 */
public interface FinanceInvoices {
    /** 已由财务核实全冲，尚未生成重开申请的订单。不用于判断退款占用。 */
    List<String> reversedOrders(List<String> orderNos);
    List<String> reversedNumbers(List<String> numbers);
    List<InvoiceRow> page(InvoiceQuery query, long offset, int size);
    List<InvoiceGroup> groups(InvoiceQuery query);
    /** 按主键倒序查询明确标记待开且无有效进项票的应付单。find 仍只返回真实申请或已登记进项票。 */
    List<PendingSupplierInvoice> pendingSuppliers(String payableNo, Long before, long offset, int limit);
    List<PendingSupplierGroup> pendingSupplierGroups();
    InvoiceRow find(String no);
    List<InvoiceAllocation> allocations(List<String> requests);
    List<InvoiceAttachment> files(String invoiceNo);
    List<InvoiceReservation> reserved(List<String> orderNos, String excluding);
    void lock(String no, long version);
    void apply(String no, String userNo, String clubCode, InvoiceProfile profile, List<InvoiceAllocation> items, long actor);
    void revise(InvoiceRow row, InvoiceProfile profile, long actor);
    void cancel(InvoiceRow row, long actor);
    void issue(InvoiceRow row, List<InvoiceAllocation> items, InvoiceSource source, long actor);
    /** 已锁定的销项票换件前校验原申请、蓝票和订单仍一一对应，金额须一致。 */
    void verifyDocumentOrder(InvoiceRow row, String orderNo);
    void replace(InvoiceRow row, InvoiceSource source, long actor);
    void supplier(String payableNo, long version, InvoiceProfile profile, InvoiceSource source, long actor);
}
