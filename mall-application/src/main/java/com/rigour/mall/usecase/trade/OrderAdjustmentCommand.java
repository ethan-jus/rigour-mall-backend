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
        @Schema(description = "当前订单并发版本。") @Positive(message = "订单版本号无效，请刷新后重试") long version,
        @Schema(description = "APPLY 应用销售折扣，RESTORE 恢复原折扣。") @NotNull(message = "请选择设置销售折扣或恢复原折扣") OrderAdjustmentAction action,
        @Schema(description = "应用时选中的规则ID。")
        @Pattern(regexp = "[1-9][0-9]{0,18}", message = "规则编号无效，请重新选择折扣规则") String ruleId,
        @Schema(description = "应用的销售折扣基点，须命中当前订单的可选档位。恢复原价时不传。",
                minimum = "1000", maximum = "10000", multipleOf = 100) Integer rateBps,
        @Schema(description = "人工操作说明。") @Size(max = 255, message = "操作说明不能超过 255 个字符") String reason) {}
