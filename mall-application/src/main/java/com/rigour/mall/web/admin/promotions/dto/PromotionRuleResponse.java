package com.rigour.mall.web.admin.promotions.dto;

import com.rigour.mall.catalog.api.promotion.PromotionItem;
import com.rigour.mall.catalog.api.promotion.PromotionRuleStatus;
import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 买赠规则、商品明细以及当前操作者可执行的动作。
 *
 * @param name 活动名称。
 * @param ruleNo 稳定的规则业务编号。
 * @param condition 普通规则的条件商品，默认满额赠为空。
 * @param minOrderAmount 折前订单金额门槛，人民币元。
 * @param gift 当前赠品，历史残缺规则可能为空。
 * @param status 当前生效状态。
 * @param allowedActions 当前操作人可执行的规则动作。
 * @param enabled 普通活动为 true，默认活动根据是否关闭返回。
 * @param ruleType 普通商品买赠或默认满额赠。
 * @param version 下一次写操作需要提供的版本。
 * @param activatedAt 最近一次生效时间，未曾生效时为空。
 */
public record PromotionRuleResponse(
        @Schema(description = "活动名称") String name,
        @Schema(description = "稳定的规则业务编号") String ruleNo,
        @Schema(description = "普通规则的条件商品，默认满额赠为空") PromotionItem condition,
        @Schema(description = "折前订单金额门槛，人民币元") BigDecimal minOrderAmount,
        @Schema(description = "当前赠品，历史残缺规则可能为空") PromotionItem gift,
        @Schema(description = "当前生效状态") PromotionRuleStatus status,
        @Schema(description = "当前操作人可执行的规则动作") List<PromotionAction> allowedActions,
        @Schema(description = "普通活动为 true，默认活动根据是否关闭返回") boolean enabled,
        @Schema(description = "普通商品买赠或默认满额赠") PromotionRuleType ruleType,
        @Schema(description = "下一次写操作需要提供的版本") long version,
        @Schema(description = "最近一次生效时间，未曾生效时为空") Instant activatedAt) {}
