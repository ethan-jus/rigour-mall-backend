package com.rigour.mall.finance.api.ledger;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 财务账款原始读数。应收和应付仅共用应用汇总所需字段，原表仍按业务分离。
 *
 * @param id 内部主键，仅用于稳定游标和账款单据的附件归属。
 * @param accountNo 应收或应付单号。
 * @param orderNo 销售订单号，应付为空。
 * @param clubCode 付款俱乐部编码，个人订单为空。
 * @param supplierCode 应付供应商编号，应收为空。
 * @param purchaseNo 供应商采购验收单号。
 * @param amount 应收扣除调减后的净额或供应商应付金额。
 * @param paidAmount 累计已核销收款或已确认付款。
 * @param dueDate 约定到期日。
 * @param status 账款结算状态。
 * @param version 账款乐观锁版本。
 * @param confirmedAt 最近核销或付款登记时间，UTC。
 * @param receiptTransactionNo 应收单仅有一笔有效全额核销时对应的收款流水号。
 * @param lastPaymentNo 最近一次真实供应商付款单号，仅用于补传。
 * @param invoiceNo 进项票内部唯一编号，用于判断是否已登记。
 * @param printedNo 当前有效供应商票面号码，未登记为空。
 * @param invoiceIssuedAt 进项票登记的开具时间（UTC），未登记为空。
 */
public record LedgerBalance(
        long id,
        String accountNo,
        String orderNo,
        String clubCode,
        String supplierCode,
        String purchaseNo,
        BigDecimal amount,
        BigDecimal paidAmount,
        LocalDate dueDate,
        LedgerStatus status,
        long version,
        LocalDateTime confirmedAt,
        String receiptTransactionNo,
        String lastPaymentNo,
        String invoiceNo,
        String printedNo,
        LocalDateTime invoiceIssuedAt) {}
