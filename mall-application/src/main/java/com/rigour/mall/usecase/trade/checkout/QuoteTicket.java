package com.rigour.mall.usecase.trade.checkout;

import java.time.Instant;

/**
 * 有截止时间的预结算凭据。
 * @param token 只返回给当前买家的随机号和签名
 * @param expiresAt 固定截止时间，读取不会续期
 * @param selectionId 此次已确认的赠品规则编号，无赠品时为空
 * @param termsHash 服务端当次核验的成交条件摘要
 */
record QuoteTicket(String token, Instant expiresAt, String selectionId, String termsHash) {}
