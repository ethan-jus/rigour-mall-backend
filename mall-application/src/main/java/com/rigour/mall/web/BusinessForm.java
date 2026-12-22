package com.rigour.mall.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.rigour.mall.foundation.BusinessError;

/** 只记录首个禁止提交的字段名。绑定结束后再抛业务异常，避免被 JSON 解析器包装成通用格式错误。 */
public abstract class BusinessForm {
    private String unexpected;

    @JsonAnySetter
    protected final void unexpectedField(String name, Object ignored) {
        if (unexpected == null && !acceptsExtra(name)) unexpected = name;
    }

    /** 默认拒绝未声明字段。存在历史扩展字段的接口可以明确放行。 */
    protected boolean acceptsExtra(String name) {
        return false;
    }

    public final void checkFields(BusinessError error) {
        if (unexpected != null) throw error.field(unexpected);
    }
}
