package com.rigour.mall.web.admin.trade;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** 现金折扣规则启用或停用。 */
public record CashOrderRuleStatusRequest(
        @Schema(description = "当前并发版本。") @Positive(message = "规则版本号无效，请刷新后重试") long version,
        @Schema(description = "是否启用现金折扣规则。") @NotNull(message = "请选择启用状态") Boolean enabled) {}
