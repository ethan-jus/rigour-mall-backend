package com.rigour.mall.trade.api;

/** 订单结算支付状态。 */
public enum OrderPaymentStatus {
    /** 现金待支付或账期未结清。 */
    UNPAID,
    /** 现金已支付或账期已结清。 */
    PAID,
    /** 交易已取消或未收款即关闭。 */
    CANCELED
}
