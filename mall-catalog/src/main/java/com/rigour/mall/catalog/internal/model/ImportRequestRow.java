package com.rigour.mall.catalog.internal.model;

/**
 * 批量导入请求的持久化占位及首次业务结果。
 *
 * @param requestHash 文件内容和导入策略共同计算的 SHA-256 摘要
 * @param resultJson 已完成导入的 JSON 回执，首次占位时为空
 */
public record ImportRequestRow(String requestHash, String resultJson) {}
