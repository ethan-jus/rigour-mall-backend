package com.rigour.mall.web.admin.catalog.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 后台货架品类筛选的一项选项。
 *
 * @param categoryCode 品类业务编码，选中后用于货架列表的品类过滤。
 * @param categoryName 在筛选下拉框中展示的品类名称。
 */
public record CategoryOption(
        @Schema(description = "用于过滤货架的品类业务编码") String categoryCode,
        @Schema(description = "在筛选下拉框中展示的品类名称") String categoryName) {}
