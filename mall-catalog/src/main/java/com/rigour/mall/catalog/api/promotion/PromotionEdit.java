package com.rigour.mall.catalog.api.promotion;

import java.math.BigDecimal;

/**
 * 保存普通商品买赠规则的业务参数。
 *
 * @param name 可选名称，未填写时使用条件商品生成名称。
 * @param condition 符合规则需购买的条件规格。
 * @param minOrderAmount 折前订单金额门槛，人民币元，零表示无金额门槛。
 * @param gift 满足条件时赠送的规格。
 */
public record PromotionEdit(
        String name,
        PromotionItemInput condition,
        BigDecimal minOrderAmount,
        PromotionItemInput gift) {}
