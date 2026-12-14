package com.rigour.mall.catalog.api.dto;

import com.rigour.mall.catalog.api.enums.CatalogSort;

/**
 * 小程序公开商品查询及排序条件。
 *
 * @param categoryCode 需匹配的品类业务编码，可省略。
 * @param keyword 匹配商品或品类名称以及商品或 SKU 编码的查询词，可省略。
 * @param sort 商品排序规则，未指定时使用默认展示顺序。
 * @param page 从 1 开始的页码。
 * @param size 每页最多返回的条数，允许 1 至 100。
 */
public record ProductSearch(String categoryCode, String keyword, CatalogSort sort, int page, int size) {}
