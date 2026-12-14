package com.rigour.mall.web.admin.catalog.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 在售商品批量导入结果。
 *
 * @param createdCount 成功新增货架的行数
 * @param updatedCount 成功覆盖已有货架的行数
 * @param skippedCount 按重复处理策略跳过的行数
 * @param failedCount 解析或业务保存失败的行数
 * @param errors 失败行及原因，按工作簿实际行号返回
 */
public record CatalogListingImportResponse(
        @Schema(description = "成功新增数") int createdCount,
        @Schema(description = "成功更新数") int updatedCount,
        @Schema(description = "按策略跳过数") int skippedCount,
        @Schema(description = "失败数") int failedCount,
        @Schema(description = "按 Excel 实际行号排列的失败明细") List<CatalogListingImportError> errors) {}
