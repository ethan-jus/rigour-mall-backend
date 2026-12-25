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
                   String reason, boolean hasFile, String reopenedRequestNo, String reopenedStatus, boolean latest) {}
    java.util.List<History> history(String keyword, String redNo, long offset, int limit);
    Receipt receipt(String redNo);
    void registerFile(String redNo, String reason, String digest, InvoiceSource source, long operator);
    Source lockReopen(Receipt receipt);
    void linkReopen(Receipt receipt, InvoiceAllocation item, long operator);
    Result record(Receipt receipt, long operator);
}
