package com.rigour.mall.trade.api;

/** 已进入履约的订单主状态。 */
public enum OrderFulfillmentStatus {
    /** 已放行，全部商品尚未出库。 */
    PENDING_OUTBOUND,
    /** 部分商品出库，仍有应交商品未出库。 */
    PARTIAL_OUTBOUND,
    /** 应交商品已出库，仍待有效签收。 */
    PENDING_SIGN,
    /** 所有应交商品已有效签收，整单完成。 */
    COMPLETED
}
