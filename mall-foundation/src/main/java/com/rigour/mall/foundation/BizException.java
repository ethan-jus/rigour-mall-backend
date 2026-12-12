package com.rigour.mall.foundation;

import java.util.Objects;

/**
 * 统一领域业务异常，由 mall-application 全局异常处理器转换为 RFC 9457 ProblemDetail。
 */
public class BizException extends RuntimeException {
    private final ErrorCode errorCode;

    public BizException(ErrorCode errorCode, String detail) {
        super(detail);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
    }

    public BizException(ErrorCode errorCode, String detail, Throwable cause) {
        super(detail, cause);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
    }

    public ErrorCode errorCode() {
        return this.errorCode;
    }

    public int httpStatus() {
        return this.errorCode.httpStatus();
    }

    public static BizException badRequest(String detail) {
        return new BizException(ErrorCode.INVALID_PARAMETER, detail);
    }

    public static BizException unauthorized(String detail) {
        return new BizException(ErrorCode.UNAUTHENTICATED, detail);
    }

    public static BizException forbidden(String detail) {
        return new BizException(ErrorCode.FORBIDDEN, detail);
    }

    public static BizException notFound(String detail) {
        return new BizException(ErrorCode.NOT_FOUND, detail);
    }

    public static BizException versionConflict(String detail) {
        return new BizException(ErrorCode.VERSION_CONFLICT, detail);
    }

    public static BizException duplicate(String detail) {
        return new BizException(ErrorCode.DUPLICATE_RESOURCE, detail);
    }

    public static BizException stateConflict(String detail) {
        return new BizException(ErrorCode.STATE_CONFLICT, detail);
    }
}
