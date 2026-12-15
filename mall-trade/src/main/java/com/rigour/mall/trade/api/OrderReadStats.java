package com.rigour.mall.trade.api;

import java.math.BigDecimal;

/**
 * 当前过滤范围内统计，每个订单只计一次。
 *
 * @param orderCount 订单总数。
 * @param totalPayableAmount 订单应付金额合计，人民币元。
 * @param pendingPaymentOrderCount 待支付或待授权订单数。
 * @param paidOrderCount 已支付或已授权订单数。
 */
public record OrderReadStats(
        long orderCount,
        BigDecimal totalPayableAmount,
        long pendingPaymentOrderCount,
        long paidOrderCount) {}
