package com.rigour.mall.catalog.api.dto;

import java.util.List;

/**
 * 后台货架分页结果及渠道统计。
 *
 * @param items 当前分页的货架数据，无匹配记录时返回空列表。
 * @param total 符合名称、品类及状态筛选条件的货架记录数。
 * @param page 当前页码，从 1 开始。
 * @param size 请求的每页条数。
 * @param stats 小程序渠道未删除货架的汇总，独立于本次列表筛选。
 */
public record ListingPage(List<Listing> items, long total, int page, int size, Stats stats) {}
