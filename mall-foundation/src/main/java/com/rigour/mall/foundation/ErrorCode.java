package com.rigour.mall.foundation;

/**
 * 全系统统一机器可读业务错误码，与 HTTP 状态码一一对应。
 */
public enum ErrorCode {
    VALIDATION_FAILED(400),
    INVALID_PARAMETER(400),
    /** 上传内容不符合商品效果图格式。 */
    INVALID_IMAGE(400),
    UNAUTHENTICATED(401),
    TOKEN_EXPIRED(401),
    FORBIDDEN(403),
    NOT_FOUND(404),
    VERSION_CONFLICT(409),
    DUPLICATE_RESOURCE(409),
    STATE_CONFLICT(409),
    /** 已发布或状态不再允许删除的货架不能移除。 */
    LISTING_NOT_DELETABLE(409),
    /** multipart 文件或请求体超过允许大小。 */
    PAYLOAD_TOO_LARGE(413),
    RATE_LIMITED(429),
    ACCOUNT_LOCKED(429),
    INTERNAL_ERROR(500),
    /** 商城已尝试调用对象存储，上游未成功完成操作。 */
    OBJECT_STORAGE_UPSTREAM_FAILURE(502),
    /** 所需存储桶未启用或配置缺失。 */
    OBJECT_STORAGE_UNAVAILABLE(503);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return this.httpStatus;
    }
}
