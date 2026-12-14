package com.rigour.mall.catalog.api.promotion;

import java.math.BigDecimal;

/**
 * 维护小程序渠道唯一默认满额赠的业务参数。
 *
 * @param enabled 是否开启默认配置，关闭时保留既有金额和赠品配置。
 * @param minOrderAmount 折前订单金额门槛，人民币元。
 * @param gift 满足满额条件后赠送的规格。
 */
public record PromotionDefaultEdit(
        boolean enabled,
        BigDecimal minOrderAmount,
        PromotionItemInput gift) {}
