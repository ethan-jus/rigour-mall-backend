package com.rigour.mall.web.admin.contract;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * 生效已确认的具体版本。
 * @param version 确认待生效版本后返回的模板主档版本号。
 */
public record PublishTemplateRequest(@NotNull @Positive Integer version) {}
