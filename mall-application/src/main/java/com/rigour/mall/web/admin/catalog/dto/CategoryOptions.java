package com.rigour.mall.web.admin.catalog.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 后台货架品类筛选的候选项结果。
 *
 * @param items 按商品库顺序返回的未删除品类选项。无候选项时为空列表。
 */
public record CategoryOptions(
        @Schema(description = "按商品库展示顺序返回的品类选项") List<CategoryOption> items) {}
