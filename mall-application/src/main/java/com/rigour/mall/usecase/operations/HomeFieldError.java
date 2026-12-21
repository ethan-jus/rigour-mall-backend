package com.rigour.mall.usecase.operations;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;

/** 首页运营配置的字段级校验失败，由全局异常处理映射到 errors[].field。 */
public final class HomeFieldError extends BizException {
    private final String field;

    public HomeFieldError(String field, String message) {
        super(ErrorCode.VALIDATION_FAILED, message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
