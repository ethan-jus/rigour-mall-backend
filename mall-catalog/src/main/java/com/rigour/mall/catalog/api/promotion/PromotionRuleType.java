package com.rigour.mall.catalog.api.promotion;

/** 小程序渠道支持的买赠类型。 */
public enum PromotionRuleType {
    /** 达到条件商品的购买数量及金额门槛后赠送。 */
    PRODUCT_GIFT,
    /** 达到默认订单金额门槛后赠送，每渠道一条。 */
    DEFAULT_GIFT
}
