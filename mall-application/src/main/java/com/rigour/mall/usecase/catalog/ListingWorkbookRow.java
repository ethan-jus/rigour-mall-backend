package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.dto.ListingImportDraft;

/**
 * 从在售商品导入文件解析的一条非空数据行。
 *
 * @param rowNumber 表格中从 1 开始的行号，CSV 引号内换行不另计行
 * @param draft 原 SKU 模板解析所得的完整货架资料，其余情况为空
 * @param productReference 十列模板的商品主档名称或 SKU 编码，其余情况为空
 * @param error 单元格校验失败原因，资料有效时为空
 */
record ListingWorkbookRow(int rowNumber, ListingImportDraft draft, String productReference, String error) {}
