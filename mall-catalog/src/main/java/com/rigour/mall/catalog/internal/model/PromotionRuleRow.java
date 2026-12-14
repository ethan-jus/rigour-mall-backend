package com.rigour.mall.catalog.internal.model;

import com.rigour.mall.catalog.api.promotion.PromotionRuleStatus;
import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 促销主表当前版本以及渠道状态。
 *
 * @param id 内部记录主键。
 * @param ruleNo 规则业务编号。
 * @param name 促销规则名称。
 * @param ruleType 活动业务类型。
 * @param status 持久化活动状态。
 * @param minOrderAmount 折前金额门槛。
 * @param version 乐观锁版本号。
 * @param activatedTime 最近生效时间，统一使用 UTC。
 */
public record PromotionRuleRow(
        long id,
        String ruleNo,
        String name,
        PromotionRuleType ruleType,
        PromotionRuleStatus status,
        BigDecimal minOrderAmount,
        long version,
        LocalDateTime activatedTime) {}
