package com.rigour.mall.usecase.catalog;

import java.util.List;

/**
 * 一次导入的持久化处理结果。
 *
 * @param createdCount 成功新增货架的行数
 * @param updatedCount 成功更新原货架的行数
 * @param skippedCount 根据导入重复策略而跳过的行数
 * @param failedCount 解析或业务保存失败的行数
 * @param errors 按工作簿实际行号排序的失败明细
 */
public record ListingImportOutcome(
        int createdCount, int updatedCount, int skippedCount, int failedCount, List<ListingImportRowError> errors) {}
