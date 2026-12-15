package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 后台订单查询结果。
 *
 * @param stats 当前筛选范围内的聚合统计。
 * @param items 订单当前页。
 * @param total 相同筛选范围内的订单总数。
 * @param page 页码，从 1 开始。
 * @param size 本页容量，从 1 到 100。
 */
public record OrderListPage(
        @Schema(description = "当前筛选范围内的聚合统计。") OrderListStats stats,
        @Schema(description = "订单当前页。") List<OrderListRow> items,
        @Schema(description = "相同筛选范围内的订单总数。") long total,
        @Schema(description = "页码，从 1 开始。") int page,
        @Schema(description = "本页容量，从 1 到 100。") int size) {}
