package com.rigour.mall.catalog.api.checkout;

import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import java.math.BigDecimal;

/**
 * 已生效的规则及核验结算所需的门槛商品和赠品。
 *
 * @param ruleId 促销规则内部主键，用于保存既有交易表的关联。
 * @param ruleNo 促销规则业务编号。
 * @param ruleName 促销规则名称。
 * @param ruleType PRODUCT_GIFT 商品买赠，DEFAULT_GIFT 默认满额赠。
 * @param minOrderAmount 折扣前商品金额门槛，单位为人民币元。
 * @param version 促销规则版本。
 * @param condition 商品买赠的门槛 SKU，默认满额赠为空。
 * @param gift 可用于该规则的赠品规格。
 */
public record CheckoutGiftRule(
        long ruleId, String ruleNo, String ruleName, PromotionRuleType ruleType, BigDecimal minOrderAmount,
        long version, CheckoutPromotionItem condition, CheckoutPromotionItem gift) {}
