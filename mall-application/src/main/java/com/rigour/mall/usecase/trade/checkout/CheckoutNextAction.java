package com.rigour.mall.usecase.trade.checkout;

/** 新单创建后的买家操作。 */
public enum CheckoutNextAction {
    /** 发起微信支付，收到真实支付结果前不放行。 */
    PAY,
    /** 完成账期合同签署，合同生效前不放行。 */
    SIGN_CONTRACT,
    /** 账期已签署且已放行，查看订单进度。 */
    VIEW_ORDER
}
