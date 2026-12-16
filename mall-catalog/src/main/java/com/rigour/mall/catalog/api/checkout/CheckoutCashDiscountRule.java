package com.rigour.mall.catalog.api.checkout;

import java.math.BigDecimal;

/**
 * 报价时有效且适用收货省份的一项现金折扣。
 *
 * @param ruleId 折扣规则内部主键。
 * @param ruleCode 折扣规则业务编码。
 * @param ruleName 折扣规则名称。
 * @param minOrderAmount 折扣前商品金额门槛，单位为人民币元。
 * @param discountRate 成交价格倍率，例如 0.8000 表示八折。
 * @param version 折扣规则版本。
 */
public record CheckoutCashDiscountRule(
        long ruleId, String ruleCode, String ruleName, BigDecimal minOrderAmount, BigDecimal discountRate, long version) {}
