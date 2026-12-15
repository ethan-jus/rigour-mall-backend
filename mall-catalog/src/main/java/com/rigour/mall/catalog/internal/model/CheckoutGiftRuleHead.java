package com.rigour.mall.catalog.internal.model;

import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import java.math.BigDecimal;

/**
 * 待组装门槛与赠品的促销规则主体。
 *
 * @param ruleId 规则内部主键。
 * @param ruleNo 规则业务编号。
 * @param ruleName 规则名称。
 * @param ruleType 规则类型。
 * @param minOrderAmount 折扣前商品金额门槛。
 * @param version 规则版本。
 */
public record CheckoutGiftRuleHead(
        long ruleId, String ruleNo, String ruleName, PromotionRuleType ruleType,
        BigDecimal minOrderAmount, long version) {}
