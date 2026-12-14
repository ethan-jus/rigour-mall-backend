package com.rigour.mall.catalog.internal.model;

/**
 * 同一幂等键已认领的请求摘要及成功响应。
 *
 * @param requestHash 调用请求规范化后的 SHA-256。
 * @param resultJson 已成功调用的结果，尚未完成时为空。
 */
public record PromotionRequestRow(
        String requestHash,
        String resultJson) {}
