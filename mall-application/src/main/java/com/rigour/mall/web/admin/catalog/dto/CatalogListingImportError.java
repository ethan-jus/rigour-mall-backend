package com.rigour.mall.web.admin.catalog.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 在售商品批量导入的失败行。
 *
 * @param rowNumber 原文件在表格中的数据行号，从 1 开始
 * @param message 该行无法导入的校验或业务原因
 */
public record CatalogListingImportError(
        @Schema(description = "表格行号，从 1 开始，CSV 引号内换行不另计行") int rowNumber,
        @Schema(description = "本行失败原因") String message) {}
