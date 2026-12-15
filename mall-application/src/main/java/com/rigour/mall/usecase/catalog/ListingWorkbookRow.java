package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.dto.ListingImportDraft;
import com.rigour.mall.catalog.api.dto.ListingImportPatch;

/**
 * 从在售商品导入文件解析的一条非空数据行。
 *
 * @param rowNumber 表格中从 1 开始的行号，CSV 引号内换行不另计行
 * @param draft 原 SKU 模板解析所得的完整货架资料，其余情况为空
 * @param patch 十列模板解析所得的商品引用及可选变更，其余情况为空
 * @param error 单元格校验失败原因，资料有效时为空
 */
record ListingWorkbookRow(int rowNumber, ListingImportDraft draft, ListingImportPatch patch, String error) {
    String productReference() {
        return patch == null ? null : patch.productReference();
    }
}
