package com.rigour.mall.catalog.api.cash;

import java.util.List;

/**
 * 现金折扣规则的分页与同条件的生效统计。
 *
 * @param items 当前页规则。
 * @param total 符合筛选的规则总数。
 * @param page 当前页码。
 * @param size 当前每页条数。
 * @param activeCount 同一筛选范围内当前处于有效周期的启用规则数。
 */
public record CashOrderRulePage(List<CashOrderRule> items, long total, int page, int size, long activeCount) {}
