package com.rigour.mall.finance.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商城现金单的渠道到账事实。是否匹配成交订单仍须由交易域判定。
 *
 * @param orderNo 已授权的订单编号。
 * @param payments 渠道到账笔数。
 * @param pricingVersion 唯一一笔到账对应的报价版本。
 * @param channelTransactionNo 仅在唯一一笔成功到账时核验渠道原始交易号。
 * @param checkedAt 读取时的数据库时间，UTC。
 *
 * @param paidAmount CNY 已核验支付金额总和。
 * @param paidAt 最近已核验到账时间，UTC。
 */
public record OrderCashPaymentRead(
        String orderNo,
        BigDecimal paidAmount,
        LocalDateTime paidAt,
        long payments,
        Integer pricingVersion,
        String channelTransactionNo,
        LocalDateTime checkedAt) {}
