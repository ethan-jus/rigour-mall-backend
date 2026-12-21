package com.rigour.mall.web.mini.trade;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

/** 局部变更购物车，一次可批量勾选或取消。 */
public record CartChanges(
        @Schema(description = "同一主体的变更项，每行只允许出现一次。")
        @NotEmpty(message = "请选择要修改的购物车明细") @Size(max = 100, message = "一次最多修改 100 条购物车明细")
        List<@NotNull(message = "购物车明细不能为空") @Valid CartEdit> items) {

    /** 选购数量、勾选状态至少指定一个，未传的字段保留原值。 */
    public record CartEdit(
            @Schema(description = "购物车明细 ID。") @NotBlank(message = "请选择购物车明细") String itemId,
            @Schema(description = "最近读取的明细版本号。") @NotBlank(message = "缺少明细版本号，请刷新购物车后重试") String version,
            @Schema(description = "调整后的销售单位数，按箱售卖时为箱数。")
            @JsonDeserialize(using = OrderQuantityDeserializer.class)
            @Min(value = 1, message = "购买数量至少为 1") @Max(value = 1000000, message = "购买数量不能超过 1000000") Integer quantity,
            @Schema(description = "是否参与结算。") Boolean selected) {}
}
