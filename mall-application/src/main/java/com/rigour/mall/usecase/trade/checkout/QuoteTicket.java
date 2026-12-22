package com.rigour.mall.usecase.trade.checkout;

import java.time.Instant;

/**
 * 有截止时间的预结算凭据。
 * @param token 只返回给当前买家的随机号和签名
 * @param expiresAt 固定截止时间，读取不会续期
 * @param selectionId 此次已确认的赠品规则编号，无赠品时为空
 * @param orderId 签署前预分配编号，不落订单，现金或旧报价为空
 * @param agreementDigest 签约信息、明细、条款和章版本摘要
 * @param selectedRevision 本次结算行摘要，立即购买及上线前的旧报价为空
 * @param termsHash 服务端当次核验的成交条件摘要
 */
record QuoteTicket(String token, Instant expiresAt, String selectionId, String termsHash, Long orderId,
                   String agreementDigest, String selectedRevision) {}
