package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.catalog.api.checkout.CheckoutOffer;
import java.math.BigDecimal;

/** 核验货架和起订量后的原价行。 */
record OfferAmount(
        /** 商品目录当前规格。 */
        CheckoutOffer offer,
        /** 售卖数量。 */
        int quantity,
        /** 实物基础件数。 */
        int baseQty,
        /** 每个售卖单位的价格（元）。 */
        BigDecimal price,
        /** 行原价小计（元）。 */
        BigDecimal amount) {}
