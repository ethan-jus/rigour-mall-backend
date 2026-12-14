package com.rigour.mall.usecase.catalog;

/**
 * 未写入的导入行及其业务校验原因。
 *
 * @param rowNumber Excel 中从 1 开始的实际行号
 * @param message 可以返回给操作者的失败原因
 */
public record ListingImportRowError(int rowNumber, String message) {}
