package com.rigour.mall.web.admin.trade;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** 现金折扣规则启用或停用。 */
public record CashOrderRuleStatusRequest(
        @Schema(description = "当前并发版本。") @Positive long version,
        @Schema(description = "是否启用现金折扣规则。") @NotNull Boolean enabled) {}
