package com.rigour.mall.foundation;

import java.util.Objects;

/**
 * 统一领域业务异常，由 mall-application 全局异常处理器转换为 RFC 9457 ProblemDetail。
 */
public class BizException extends RuntimeException {
    private final ErrorCode errorCode;
    private final BusinessError reason;

    public BizException(ErrorCode errorCode, String detail) {
        super(detail);
        this.reason = null;
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
    }

    public BizException(ErrorCode errorCode, String detail, Throwable cause) {
        super(detail, cause);
        this.reason = null;
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
    }

    BizException(BusinessError reason, String detail, Throwable cause) {
        super(detail, cause);
        this.reason = Objects.requireNonNull(reason);
        this.errorCode = Objects.requireNonNull(reason.code());
    }

    /** 旧调用及框架校验没有细分原因，调用方仍按 errorCode 处理。 */
    public BusinessError reason() {
        return reason;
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

    /** 标出调用方可修改的请求字段，沿用原参数错误码。 */
    public static BizException badRequest(String field, String detail) {
        return new InvalidField(ErrorCode.INVALID_PARAMETER, field, detail);
    }

    /** 参数校验失败时的字段路径，禁止包含实际入参或用户隐私。 */
    public static final class InvalidField extends BizException {
        private final String field;

        public InvalidField(ErrorCode code, String field, String detail) {
            super(code, detail);
            this.field = Objects.requireNonNull(field);
        }

        InvalidField(BusinessError reason, String field, String detail) {
            super(reason, detail, null);
            this.field = Objects.requireNonNull(field);
        }

        public String field() {
            return field;
        }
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
