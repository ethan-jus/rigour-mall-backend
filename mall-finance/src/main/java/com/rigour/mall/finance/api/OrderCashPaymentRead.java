package com.rigour.mall.finance.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商城现金单已核验到账汇总。
 *
 * @param paidAmount CNY 已核验支付金额总和。
 * @param paidAt 最近已核验到账时间，UTC。
 */
public record OrderCashPaymentRead(
        BigDecimal paidAmount,
        LocalDateTime paidAt) {}
