package com.rigour.mall.usecase.operations;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;

public final class BannerFieldError extends BizException {
    private final String field;

    public BannerFieldError(String field, String message) {
        this(field, ErrorCode.VALIDATION_FAILED, message);
    }

    BannerFieldError(String field, ErrorCode code, String message) {
        super(code, message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
