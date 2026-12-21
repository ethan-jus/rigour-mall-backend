package com.rigour.mall.usecase.trade.checkout;

/** 下单来源决定成交后是否扣减购物车。 */
public enum CheckoutSource {
    /** 立即购买，不影响购物车。 */
    DIRECT,
    /** 购物车结算，只扣减本次购买的部分。 */
    CART
}
