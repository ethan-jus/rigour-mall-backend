package com.rigour.mall.usecase.finance.ledger;

import io.swagger.v3.oas.annotations.media.Schema;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 销售订单应收账款行。
 *
 * @param receivableNo 应收单号。
 * @param orderNo 关联销售订单号。
 * @param clubName 订单所属俱乐部。
 * @param buyerName 下单用户昵称。
 * @param payMode 订单支付方式编码。
 * @param overdueDays 账期订单到期后未收齐的逾期天数。
 * @param transactionNo 已结清账期单的唯一有效全额核销流水号，其他订单为可核验的渠道流水号。
 * @param receiptNo 内部收款单号，未收款或无法唯一匹配时为空。
 * @param paymentTxnNo 核实的商户支付流水，线下收款为空。
 * @param receiptWarning 核销与到账依据有差异时的核查提示。
 * @param transactionAmount 对应核销或渠道到账金额，无有效流水时为空。
 * @param amount 合同或采购单对应的应收净额或应付总额，元。
 * @param paidAmount 累计核销金额或已付金额，元。
 * @param unpaidAmount 剩余待结清金额，元。
 * @param dueDate 约定自然日，未约定时为空。
 * @param status 结算状态编码。
 * @param confirmedAt 最近财务确认时间。
 * @param version 账款乐观锁版本。
 * @param canConfirm 当前员工和单据是否允许确认。
 * @param confirmBlockReason 不可人工确认收款的原因，可确认时为空。
 */
public record ReceivableRow(
        @Schema(description = "应收单号。") String receivableNo,
        @Schema(description = "关联销售订单号。") String orderNo,
        @Schema(description = "订单所属俱乐部。") String clubName,
        @Schema(description = "下单用户昵称。") String buyerName,
        @Schema(description = "订单支付方式编码。") String payMode,
        @Schema(description = "账期订单到期后未收齐的逾期天数。") int overdueDays,
        @Schema(description = "已结清账期单的唯一有效全额核销流水号，其他订单为可核验的渠道流水号。") String transactionNo,
        @Schema(description = "内部收款单号。") String receiptNo,
        @Schema(description = "核实的商户支付流水号。") String paymentTxnNo,
        @Schema(description = "收款凭据核查提示，无异常时为空。") String receiptWarning,
        @Schema(description = "对应核销或渠道到账金额，无有效流水时为空。") BigDecimal transactionAmount,
        @Schema(description = "合同或采购单对应的应收净额或应付总额，元。") BigDecimal amount,
        @Schema(description = "累计核销金额或已付金额，元。") BigDecimal paidAmount,
        @Schema(description = "剩余待结清金额，元。") BigDecimal unpaidAmount,
        @Schema(description = "约定自然日，未约定时为空。") LocalDate dueDate,
        @Schema(description = "结算状态编码。") LedgerStatus status,
        @Schema(description = "最近财务确认时间。") Instant confirmedAt,
        @Schema(description = "账款乐观锁版本。") long version,
        @Schema(description = "当前员工和单据是否允许确认。") boolean canConfirm,
        @Schema(description = "不可人工确认收款的原因，可确认时为空。") String confirmBlockReason) implements LedgerRow {}
