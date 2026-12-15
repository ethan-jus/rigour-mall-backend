package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.catalog.api.checkout.CheckoutGiftRule;
import com.rigour.mall.catalog.api.checkout.CheckoutOffer;
import com.rigour.mall.trade.api.OrderSubmissionGift;
import com.rigour.mall.trade.api.OrderSubmissionItem;
import java.math.BigDecimal;
import java.util.List;

/** 服务端计价事实，供预结算和锁定复核共同使用。 */
record CheckoutPricing(
        /** 已确认的成交行。 */
        List<OrderSubmissionItem> items,
        /** 随单赠品快照。 */
        List<OrderSubmissionGift> gifts,
        /** 折前金额（元）。 */
        BigDecimal goods,
        /** 优惠金额（元）。 */
        BigDecimal discount,
        /** 运费（元）。 */
        BigDecimal freight,
        /** 应付金额（元）。 */
        BigDecimal payable,
        /** 本次采用的现金折扣率。 */
        BigDecimal rate,
        /** 报价页面的赠品选项。 */
        List<PromotionChoice> options,
        /** 已选择的赠品规则及版本。 */
        CheckoutGiftRule selected,
        /** 用于确认页展示及复核的商品事实。 */
        List<CheckoutOffer> offers) {}
