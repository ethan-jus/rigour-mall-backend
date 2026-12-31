package com.rigour.mall.finance.api.invoice;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 财务内部登记已核验的销项红票，不能用于发起开票或退款。 */
public interface InvoiceReversals {
    /** 以回执编号去重，原票编号、票面号、订单、申请版本及金额均取自原始核验结果。 */
    record Receipt(String receiptNo, String requestNo, String orderNo, String blueNo, String printedNo,
                   long version, BigDecimal amount, LocalDate issuedOn) {}
    record Result(String redNo, boolean created) {}
    record Source(String orderNo, String userNo, String clubCode, String title, String taxNo, String receiveEmail,
                  String invoiceType, String taxRate, BigDecimal amount, String reopenedRequestNo) {}
    record History(String requestNo, String orderNo, String blueNo, String printedNo, String redNo, String receiptNo,
                   LocalDate issuedOn, BigDecimal amount, BigDecimal totalAmount, BigDecimal credited,
                   BigDecimal creditedThroughReceipt,
                   String reason, boolean hasFile, String reopenedRequestNo, String reopenedStatus,
                   Long reopenedVersion, boolean latest) {}
    /** 已关联重开申请的锁内快照。金额为撤销前申请额（元），版本用于隔离各轮撤销与恢复。 */
    record Linked(String userNo, String clubCode, String status, long version, BigDecimal totalAmount,
                  boolean hasDocument, String lastEvent) {}
    java.util.List<History> history(String keyword, String redNo, long offset, int limit);
    Receipt receipt(String redNo);
    void registerFile(String redNo, String reason, String digest, InvoiceSource source, long operator);
    Source lockReopen(Receipt receipt);
    void linkReopen(Receipt receipt, InvoiceAllocation item, long operator);
    /** 原申请加锁后锁定其重开申请，核查唯一订单及原金额。 */
    Linked lockLinked(Source source);
    /** 恢复同一申请并同步订单分摊，不改原蓝票和红冲回执。 */
    void restoreReopen(Receipt receipt, InvoiceAllocation item, Linked previous, long operator);
    Result record(Receipt receipt, long operator);
}
