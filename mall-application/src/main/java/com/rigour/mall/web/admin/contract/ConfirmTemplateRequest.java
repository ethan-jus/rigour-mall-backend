package com.rigour.mall.web.admin.contract;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 确认模板正文并保存为待生效版本。
 * @param version 模板主档乐观锁版本。
 * @param removeSeal 本次是否移除已有电子章。省略或为 false 表示沿用。
 * @param content 合同纯文本正文，支持双花括号变量。
 */
public record ConfirmTemplateRequest(@NotNull @Positive Integer version, @NotBlank @Size(max = 50000) String content,
                                     Boolean removeSeal) {}
