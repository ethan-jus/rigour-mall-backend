package com.rigour.mall.trade.api;

/** 订单结算支付状态。 */
public enum OrderPaymentStatus {
    /** 未支付或待放行。 */
    UNPAID,
    /** 已支付或已按账期放行。 */
    PAID,
    /** 未完成支付即取消或关闭。 */
    CANCELED
}
