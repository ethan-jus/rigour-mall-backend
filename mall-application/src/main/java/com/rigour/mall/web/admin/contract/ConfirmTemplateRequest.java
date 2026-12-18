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
public record ConfirmTemplateRequest(
        @NotNull(message = "缺少合同版本号，请刷新后重试") @Positive(message = "合同版本号无效，请刷新后重试") Integer version,
        @NotBlank(message = "请填写合同正文") @Size(max = 50000, message = "合同正文不能超过 50000 个字符") String content,
        Boolean removeSeal) {}
