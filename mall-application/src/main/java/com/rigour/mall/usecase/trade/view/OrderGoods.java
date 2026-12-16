package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
/**
 * 商品概要。
 *
 * @param productName 按成交行顺序取首件商品的名称快照。
 * @param quantity 正常商品订购基础件数合计。
 * @param unitName 单行按商品主单位回显，多行使用汇总件数单位。
 * @param categoryName 首件商品可追溯的当前品类名称。
 * @param lineCount 正常成交商品行数。
 */
public record OrderGoods(
        @Schema(description = "按成交行顺序取首件商品的名称快照。") String productName,
        @Schema(description = "正常商品订购基础件数合计。") long quantity,
        @Schema(description = "商品主单位或多行汇总件数的单位名称。") String unitName,
        @Schema(description = "首件商品可追溯的当前品类名称。") String categoryName,
        @Schema(description = "正常成交商品行数。") long lineCount) {}
