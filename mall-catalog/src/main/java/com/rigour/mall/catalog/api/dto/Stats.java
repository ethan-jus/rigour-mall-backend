package com.rigour.mall.catalog.api.dto;

/**
 * 小程序渠道未删除货架的分类统计。
 *
 * @param publishedCategoryCount 有效已发布品类总数，包含暂未关联在售商品的品类。
 * @param totalCount 该渠道的全部有效货架数，包含待发布、在售和停售三种状态。
 * @param onSaleCount 处于在售状态的货架数，按货架发布记录统计。
 * @param offShelfCount 处于停售状态的货架数。
 * @param pendingCount 处于待发布状态的货架数，包含新草稿及取消发布记录。
 * @param visibleCount 计价资料有效、全链路品类均已发布且在售的小程序可见货架数。
 */
public record Stats(long publishedCategoryCount, long totalCount, long onSaleCount, long offShelfCount,
             long pendingCount, long visibleCount) {}
