package com.rigour.mall.usecase.trade;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 调整订单折扣的受控写入。
 *
 * @param version 当前订单并发版本。
 * @param action 应用销售折扣或恢复原折扣。
 * @param ruleId 应用时选择的当前有效规则ID。
 * @param rateBps 应用的倍率基点。
 * @param reason 人工操作说明。
 */
public record OrderAdjustmentCommand(
        @Schema(description = "当前订单并发版本。") @Positive long version,
        @Schema(description = "APPLY 应用销售折扣，RESTORE 恢复原折扣。") @NotNull OrderAdjustmentAction action,
        @Schema(description = "应用时选中的规则ID。") @Pattern(regexp = "[1-9][0-9]{0,18}") String ruleId,
        @Schema(description = "应用的销售折扣基点，须命中当前订单的可选档位。恢复原价时不传。",
                minimum = "9500", maximum = "9900", multipleOf = 100) Integer rateBps,
        @Schema(description = "人工操作说明。") @Size(max = 255) String reason) {}
