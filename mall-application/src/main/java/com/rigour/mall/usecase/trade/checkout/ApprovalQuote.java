package com.rigour.mall.usecase.trade.checkout;

import java.time.Instant;

/** 下单人、俱乐部和负责人号码只取服务端复核通过的报价，禁止从请求中接受接收号码。 */
public record ApprovalQuote(String userNo, String clubCode, long clubId, String ownerPhone, Instant expiresAt) {
    @Override
    public String toString() {
        return "ApprovalQuote[expiresAt=" + expiresAt + "]";
    }
}
