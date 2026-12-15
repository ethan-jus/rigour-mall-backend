package com.rigour.mall.trade.api;

/** 后台订单展示状态。 */
public enum OrderDisplayStatus {
    /** 现金单待付款。 */
    PENDING_PAYMENT,
    /** 账期单待签约放行。 */
    PENDING_AUTHORIZATION,
    /** 待出库。 */
    PENDING_OUTBOUND,
    /** 部分出库。 */
    PARTIAL_OUTBOUND,
    /** 客户待签收。 */
    PENDING_SIGN,
    /** 已完成。 */
    COMPLETED,
    /** 已取消。 */
    CANCELED,
    /** 已关闭。 */
    CLOSED
}
