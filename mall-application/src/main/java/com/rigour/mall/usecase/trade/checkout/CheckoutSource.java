package com.rigour.mall.usecase.trade.checkout;

/** 下单来源决定成交后是否扣减采购单。 */
public enum CheckoutSource {
    /** 立即购买，不影响采购单。 */
    DIRECT,
    /** 采购单结算，只扣减本次购买的部分。 */
    CART
}
