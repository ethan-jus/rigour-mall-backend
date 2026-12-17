package com.rigour.mall.web.admin.promotions.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 生效或取消生效买赠规则。
 *
 * @param active 为 true 时请求生效，为 false 时取消生效。
 * @param version 最近查询的规则版本。
 */
public record PromotionStatusRequest(
        @NotNull(message = "请选择是否生效") @Schema(description = "为 true 时请求生效，为 false 时取消生效") Boolean active,
        @NotNull(message = "缺少版本信息，请刷新后重试") @Min(value = 1, message = "版本信息无效，请刷新后重试")
        @Schema(description = "最近查询的规则版本") Long version) {}
