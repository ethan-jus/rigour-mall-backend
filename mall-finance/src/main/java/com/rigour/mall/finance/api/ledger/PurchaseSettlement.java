package com.rigour.mall.finance.api.ledger;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 已核准的采购结算原单。金额、供应商及票据要求必须由确认方明确提供，不能从库存或参考报价推算。
 * 合格件数只用于复核整张验收单；账期和税票条件保留确认时的原值。
 */
public record PurchaseSettlement(String settlementNo, String receiptNo, String supplierCode, long qualifiedQty,
                                 BigDecimal amount, LocalDate dueDate, String settlementMode,
                                 String taxRate, String invoiceType, boolean invoiceRequested) {
    /** 仅首次建单记录新建审计，重复送达返回原应付编号。 */
    public record Result(String payableNo, boolean created) {}
}
