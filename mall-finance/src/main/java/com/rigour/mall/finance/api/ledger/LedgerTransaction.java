package com.rigour.mall.finance.api.ledger;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商城在线支付的已到账流水。只来源于成功交易，财务核销不生成支付。
 *
 * @param orderNo 商户销售订单号。
 * @param transactionNo 渠道流水号，按原支付记录核验。
 * @param channel 渠道编码。
 * @param amount 已到账的人民币金额。
 * @param pricingVersion 原支付绑定的订单报价版本。
 * @param paidAt 支付渠道到账时间，UTC。
 * @param checkedAt 本次读取的数据库 UTC 时间，只用于核验，不落库。
 */
public record LedgerTransaction(
        String orderNo,
        String transactionNo,
        String channel,
        BigDecimal amount,
        Integer pricingVersion,
        LocalDateTime paidAt,
        LocalDateTime checkedAt) {}
