package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * 同一查询范围内的订单统计。
 *
 * @param orderCount 符合筛选的订单数。
 * @param totalPayableAmount 符合筛选的订单应付合计，人民币元。
 * @param pendingPaymentOrderCount 待支付订单数，包含已放行未结清的账期单。
 * @param paidOrderCount 已支付订单数，账期按全额结清统计。
 * @param waitingCashOrderCount 待支付现金单数。
 * @param waitingCreditOrderCount 待支付账期单数。
 * @param releasedCashOrderCount 已支付现金单数。
 * @param releasedCreditOrderCount 实际已结清账期单数。
 * @param pendingReviewCount 待审核售后单数，按售后单号去重。
 * @param pendingReviewOrderCount 涉及的销售订单数。
 */
public record OrderListStats(
        @Schema(description = "符合筛选的订单数。") long orderCount,
        @Schema(description = "符合筛选的订单应付合计，人民币元。") BigDecimal totalPayableAmount,
        @Schema(description = "待支付订单数，包含已放行未结清的账期单。") long pendingPaymentOrderCount,
        @Schema(description = "已支付订单数，账期按全额结清统计。") long paidOrderCount,
        @Schema(description = "待支付现金单数。") long waitingCashOrderCount,
        @Schema(description = "待支付账期单数。") long waitingCreditOrderCount,
        @Schema(description = "已支付现金单数。") long releasedCashOrderCount,
        @Schema(description = "实际已结清账期单数。") long releasedCreditOrderCount,
        @Schema(description = "当前筛选下待审核的售后单数，无售后查看权限时为空。") Long pendingReviewCount,
        @Schema(description = "当前筛选下有待审核售后的订单数，无售后查看权限时为空。") Long pendingReviewOrderCount) {}
