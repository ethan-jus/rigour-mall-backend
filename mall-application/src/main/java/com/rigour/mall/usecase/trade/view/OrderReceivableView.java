package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * 当前订单关联的真实应收账款。
 *
 * @param receivableNo 财务应收编号。
 * @param status 财务应收业务状态。
 * @param receivableAmount 原始应收，人民币元。
 * @param receivedAmount 已核销实收，人民币元。
 * @param adjustedAmount 已确认冲减的应收金额，独立于实收、退款。
 * @param outstandingAmount 尚未收款的余额，人民币元。
 * @param dueAt 财务到期日的北京时间零点。
 */
public record OrderReceivableView(
        @Schema(description = "财务应收编号。") String receivableNo,
        @Schema(description = "财务应收状态。") String status,
        @Schema(description = "原始应收，人民币元。") BigDecimal receivableAmount,
        @Schema(description = "已核销实收，人民币元。") BigDecimal receivedAmount,
        @Schema(description = "累计已冲减应收金额，人民币元，不计入退款。") BigDecimal adjustedAmount,
        @Schema(description = "尚未收款的余额，人民币元。") BigDecimal outstandingAmount,
        @Schema(description = "财务到期日的北京时间零点。") Instant dueAt) {}
