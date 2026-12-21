package com.rigour.mall.trade.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 待超时核验的现金订单。查单后必须重新校验整份快照。
 *
 * @param id 订单主键，用于相同截止时刻的稳定翻页
 * @param orderNo 订单编号
 * @param version 订单并发版本
 * @param pricingVersion 交易价格版本
 * @param payableAmount 本版应付金额，含运费
 * @param deadline 下单冻结的付款截止时刻，UTC，截止时刻付款仍有效
 */
public record ExpiringCash(long id, String orderNo, long version, int pricingVersion,
                           BigDecimal payableAmount, LocalDateTime deadline) {}
