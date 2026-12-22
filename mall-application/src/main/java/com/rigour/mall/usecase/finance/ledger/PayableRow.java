package com.rigour.mall.usecase.finance.ledger;

import io.swagger.v3.oas.annotations.media.Schema;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 供应商采购账款行。
 *
 * @param payableNo 供应商应付单号。
 * @param purchaseNo 采购验收单号。
 * @param supplierCode 供应商编号。
 * @param supplierName 供应商全称。
 * @param supplierShortName 供应商简称。
 * @param goods 本次采购验收合格商品摘要。
 * @param settlementMode 供应商结算方式编码。
 * @param taxRate 供应商税率编码。
 * @param invoiceType 进项开票类型编码。
 * @param invoiceStatus 供应商进项票状态。NOT_APPLIED 尚未上传且没有待开票记录，PENDING 明确待开票，ISSUED 已开票。
 * @param invoiceRequestNo 进项票关联的应付编号，尚无发票记录时为空。
 * @param invoiceNo 进项票面号码，未登记为空。
 * @param invoiceIssuedAt 进项票面开具时间，未登记为空。
 * @param canSupplement 当前员工是否可在结清后补传图片。
 * @param amount 采购验收单关联的供应商应付总额，单位为元。
 * @param paidAmount 供应商账款累计已付金额，单位为元。
 * @param unpaidAmount 应付总额减累计已付金额，单位为元。
 * @param dueDate 供应商账款付款到期日，未约定时为空。
 * @param status 结算状态编码。
 * @param confirmedAt 最近财务确认时间。
 * @param version 账款乐观锁版本。
 * @param canConfirm 当前员工和单据是否允许确认。
 */
public record PayableRow(
        @Schema(description = "供应商应付单号。") String payableNo,
        @Schema(description = "采购验收单号。") String purchaseNo,
        @Schema(description = "供应商编号。") String supplierCode,
        @Schema(description = "供应商全称。") String supplierName,
        @Schema(description = "供应商简称。") String supplierShortName,
        @Schema(description = "本次采购验收合格商品摘要。") String goods,
        @Schema(description = "供应商结算方式编码。") String settlementMode,
        @Schema(description = "供应商税率编码。") String taxRate,
        @Schema(description = "进项开票类型编码。") String invoiceType,
        @Schema(description = "供应商进项票状态。NOT_APPLIED 尚未上传且没有待开票记录，PENDING 明确待开票，ISSUED 已开票。") InvoiceStatus invoiceStatus,
        @Schema(description = "进项票关联的应付编号，尚无发票记录时为空。") String invoiceRequestNo,
        @Schema(description = "进项票面号码，未登记为空。") String invoiceNo,
        @Schema(description = "进项票面开具时间，未登记为空。") Instant invoiceIssuedAt,
        @Schema(description = "当前员工是否可在结清后补传图片。") boolean canSupplement,
        @Schema(description = "采购验收单关联的供应商应付总额，单位为元。") BigDecimal amount,
        @Schema(description = "供应商账款累计已付金额，单位为元。") BigDecimal paidAmount,
        @Schema(description = "应付总额减累计已付金额，单位为元。") BigDecimal unpaidAmount,
        @Schema(description = "供应商账款付款到期日，未约定时为空。") LocalDate dueDate,
        @Schema(description = "结算状态编码。") LedgerStatus status,
        @Schema(description = "最近财务确认时间。") Instant confirmedAt,
        @Schema(description = "账款乐观锁版本。") long version,
        @Schema(description = "当前员工和单据是否允许确认。") boolean canConfirm) implements LedgerRow {}
