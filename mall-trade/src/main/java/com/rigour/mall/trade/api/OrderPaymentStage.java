package com.rigour.mall.trade.api;

/** 按支付或账期授权的列表分组。 */
public enum OrderPaymentStage {
    /** 待支付或待账期授权。 */
    WAITING,
    /** 已支付或已授权。 */
    RELEASED
}
