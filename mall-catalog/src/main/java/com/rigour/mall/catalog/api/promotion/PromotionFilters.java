package com.rigour.mall.catalog.api.promotion;

/**
 * 普通促销规则的分页查询条件。
 *
 * @param keyword 匹配名称和规则编号的关键字，可为空。
 * @param status 按规则状态筛选，可为空。
 * @param page 从一开始的页码。
 * @param size 每页容量。
 */
public record PromotionFilters(
        String keyword,
        PromotionRuleStatus status,
        int page,
        int size) {}
