package com.rigour.mall.usecase.trade.checkout;

/** 规范化后的单个货架购买意向。 */
public record PurchaseLine(
        /** 当前在售编号。 */
        String offerId,
        /** 商品规格编码。 */
        String skuCode,
        /** 购买的售卖单位数。 */
        int quantity) {}
