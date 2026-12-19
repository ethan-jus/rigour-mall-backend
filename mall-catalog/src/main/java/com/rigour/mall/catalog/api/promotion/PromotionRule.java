package com.rigour.mall.catalog.api.promotion;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 商品买赠规则及归属的有效明细。
 *
 * @param name 规则展示名称。
 * @param ruleNo 稳定的促销业务编号。
 * @param condition 普通规则的购买条件，默认满额赠为空。
 * @param minOrderAmount 折前订单金额门槛，人民币元。
 * @param gift 规则配置的赠品。
 * @param status 规则当前状态。
 * @param ruleType 用于区分普通买赠与默认满额赠。
 * @param version 用于并发控制的最新规则版本。
 * @param activatedAt 最近一次实际生效的时间，未曾生效时为空。
 * @param orderedDraft 待删除的草稿是否已被订单实际引用，旧幂等结果可为空。
 */
public record PromotionRule(
        String name,
        String ruleNo,
        PromotionItem condition,
        BigDecimal minOrderAmount,
        PromotionItem gift,
        PromotionRuleStatus status,
        PromotionRuleType ruleType,
        long version,
        Instant activatedAt,
        Boolean orderedDraft) {}
