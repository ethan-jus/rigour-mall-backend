package com.rigour.mall.web.admin.promotions.dto;

import com.rigour.mall.catalog.api.promotion.PromotionEdit;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * 按乐观锁编辑一条普通买赠规则。
 *
 * @param name 可选规则名称，省略时保留原有名称。
 * @param condition 需要购买的条件规格和数量。
 * @param minOrderAmount 折前订单门槛（元），为 0 时不限制金额。
 * @param gift 满足门槛后赠送的规格和数量。
 * @param version 查询取得的当前规则版本。
 */
public record PromotionUpdateRequest(
        @Size(max = 120, message = "规则名称不能超过 120 个字符") @Schema(description = "可选规则名称，省略时保留原有名称") String name,
        @NotNull(message = "请选择条件商品") @Valid
        @Schema(description = "需要购买的条件规格和数量") PromotionItemRequest condition,
        @NotNull(message = "请填写订单金额门槛，不限金额请填 0") @DecimalMin(value = "0", message = "订单金额门槛不能为负数")
        @Digits(integer = 17, fraction = 4, message = "金额门槛最多允许 17 位整数和 4 位小数")
        @Schema(description = "折前订单门槛（元），为 0 时不限制金额") BigDecimal minOrderAmount,
        @NotNull(message = "请选择赠送商品") @Valid @Schema(description = "满足门槛后赠送的规格和数量") PromotionItemRequest gift,
        @NotNull(message = "缺少版本信息，请刷新后重试") @Min(value = 1, message = "版本信息无效，请刷新后重试")
        @Schema(description = "查询取得的当前规则版本") Long version) {

    public PromotionEdit edit() {
        return new PromotionEdit(name, condition.item(), minOrderAmount, gift.item());
    }
}
