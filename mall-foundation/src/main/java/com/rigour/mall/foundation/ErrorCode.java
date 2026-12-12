package com.rigour.mall.foundation;

/**
 * 全系统统一机器可读业务错误码，与 HTTP 状态码一一对应。
 */
public enum ErrorCode {
    VALIDATION_FAILED(400),
    INVALID_PARAMETER(400),
    UNAUTHENTICATED(401),
    TOKEN_EXPIRED(401),
    FORBIDDEN(403),
    NOT_FOUND(404),
    VERSION_CONFLICT(409),
    DUPLICATE_RESOURCE(409),
    STATE_CONFLICT(409),
    RATE_LIMITED(429),
    ACCOUNT_LOCKED(429),
    INTERNAL_ERROR(500);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return this.httpStatus;
    }
}
