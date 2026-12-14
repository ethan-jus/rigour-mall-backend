package com.rigour.mall.web.admin.promotions.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 当前渠道的默认满额赠摘要及普通买赠分页。
 *
 * @param defaultPromotion 唯一默认满额赠配置，尚未配置时为空。
 * @param items 当前页的普通商品买赠规则。
 * @param total 当前筛选结果的普通规则总数。
 * @param activeCount 当前渠道已生效的普通规则总数，不受筛选影响。
 * @param page 从 1 开始的页码。
 * @param size 当前每页容量。
 */
public record PromotionPageResponse(
        @Schema(description = "唯一默认满额赠配置，尚未配置时为空") PromotionRuleResponse defaultPromotion,
        @Schema(description = "当前页的普通商品买赠规则") List<PromotionRuleResponse> items,
        @Schema(description = "当前筛选结果的普通规则总数") long total,
        @Schema(description = "当前渠道已生效的普通规则总数，不受筛选影响") long activeCount,
        @Schema(description = "从 1 开始的页码") int page,
        @Schema(description = "当前每页容量") int size) {}
