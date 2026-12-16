package com.rigour.mall.finance.api.ledger;

import java.time.LocalDateTime;

/**
 * 仅定位待核销流水，核销金额以锁定后重新读取的明细为准。
 *
 * @param id 支付记录主键，仅用于同一到账时间的游标翻页。
 * @param paidAt 渠道到账时间，UTC。
 * @param orderNo 销售订单编号。
 * @param transactionNo 微信渠道交易流水号。
 */
public record CashPaymentCandidate(long id, LocalDateTime paidAt, String orderNo, String transactionNo) {}
