package com.rigour.mall.web.admin.contract;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * 生效已确认的具体版本。
 * @param version 确认待生效版本后返回的模板主档版本号。
 */
public record PublishTemplateRequest(
        @NotNull(message = "缺少合同版本号，请刷新后重试") @Positive(message = "合同版本号无效，请刷新后重试") Integer version) {}
