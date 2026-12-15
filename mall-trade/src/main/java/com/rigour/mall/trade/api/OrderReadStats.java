package com.rigour.mall.trade.api;

import java.math.BigDecimal;

/**
 * 当前过滤范围内统计，每个订单只计一次。
 *
 * @param orderCount 订单总数。
 * @param totalPayableAmount 订单应付金额合计，人民币元。
 * @param pendingPaymentOrderCount 待支付订单数。
 * @param paidOrderCount 已支付订单数。
 * @param waitingCashOrderCount 待支付现金单数。
 * @param waitingCreditOrderCount 待支付账期单数。
 * @param releasedCashOrderCount 已支付现金单数。
 * @param releasedCreditOrderCount 实际已结清账期单数。
 */
public record OrderReadStats(
        long orderCount,
        BigDecimal totalPayableAmount,
        long pendingPaymentOrderCount,
        long paidOrderCount,
        long waitingCashOrderCount,
        long waitingCreditOrderCount,
        long releasedCashOrderCount,
        long releasedCreditOrderCount) {}
