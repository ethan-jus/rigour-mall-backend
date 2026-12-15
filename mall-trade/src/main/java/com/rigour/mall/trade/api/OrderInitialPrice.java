package com.rigour.mall.trade.api;

import java.math.BigDecimal;

/**
 * 首次建单冻结的可恢复折扣。
 *
 * @param rate 最初成交倍率，可为空。
 * @param payableAmount 最初建单应付金额，人民币元。
 */
public record OrderInitialPrice(BigDecimal rate, BigDecimal payableAmount) {}
