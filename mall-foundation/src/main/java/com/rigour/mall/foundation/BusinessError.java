package com.rigour.mall.foundation;

/**
 * 由各业务域的异常枚举实现。code 决定原有 HTTP 协议，number 是独立于枚举顺序的八位原因编号。
 * 动态提示仅传入可公开的行号、数量等信息，不可拼接原始请求、凭证或上游异常。
 */
public interface BusinessError {
    ErrorCode code();

    String name();

    String number();

    String detail();

    default BizException exception() {
        return exception(detail());
    }

    default BizException exception(String message) {
        return new BizException(this, message, null);
    }

    default BizException exception(Throwable cause) {
        return new BizException(this, detail(), cause);
    }

    default BizException field(String path) {
        return field(path, detail());
    }

    default BizException field(String path, String message) {
        return new BizException.InvalidField(this, path, message);
    }
}
