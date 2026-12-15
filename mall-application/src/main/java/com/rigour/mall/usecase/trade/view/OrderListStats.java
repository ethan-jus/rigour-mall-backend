package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * 同一查询范围内的订单统计。
 *
 * @param orderCount 符合筛选的订单数。
 * @param totalPayableAmount 符合筛选的订单应付合计，人民币元。
 * @param pendingPaymentOrderCount 待支付或待账期授权的订单数。
 * @param paidOrderCount 已支付或已账期授权放行的订单数。
 */
public record OrderListStats(
        @Schema(description = "符合筛选的订单数。") long orderCount,
        @Schema(description = "符合筛选的订单应付合计，人民币元。") BigDecimal totalPayableAmount,
        @Schema(description = "待支付或待账期授权的订单数。") long pendingPaymentOrderCount,
        @Schema(description = "已支付或已账期授权放行的订单数。") long paidOrderCount) {}
