package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * 订单支付、应收和退款事实。
 *
 * @param paymentStatus 订单支付或结清状态。
 * @param financialStatus CONFIRMED 有核验到账，NOT_CONFIRMED 暂无。
 * @param dueAt 现金支付截止时间或账期到期日换算的时间。
 * @param refundStatus 当前有记录的退款状态。
 * @param refundNo 实际退款业务编号。
 */
public record OrderPayment(
        @Schema(description = "订单支付或结清状态。") String paymentStatus,
        @Schema(description = "CONFIRMED 有核验到账，NOT_CONFIRMED 暂无。") String financialStatus,
        @Schema(description = "现金支付截止时间或账期到期日换算的时间。") Instant dueAt,
        @Schema(description = "当前有记录的退款状态。") String refundStatus,
        @Schema(description = "实际退款业务编号。") String refundNo) {}
