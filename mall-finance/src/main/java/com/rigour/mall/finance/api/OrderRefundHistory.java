package com.rigour.mall.finance.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 销售订单的一次退款处理，不能根据申请额或最后一笔状态推算累计已退金额。
 *
 * @param refundNo 退款业务编号。
 * @param afterSaleNo 原售后单号，可空。
 * @param amount 本次退款金额。
 * @param currency 币种。
 * @param status 退款状态。
 * @param refundedAt 到账时间，UTC。
 */
public record OrderRefundHistory(String refundNo, String afterSaleNo, BigDecimal amount,
                                 String currency, String status, LocalDateTime refundedAt) {}
