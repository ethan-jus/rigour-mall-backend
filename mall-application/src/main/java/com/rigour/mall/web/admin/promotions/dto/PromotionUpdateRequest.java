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
        @Size(max = 120) @Schema(description = "可选规则名称，省略时保留原有名称") String name,
        @NotNull @Valid @Schema(description = "需要购买的条件规格和数量") PromotionItemRequest condition,
        @NotNull @DecimalMin("0") @Digits(integer = 17, fraction = 4) @Schema(description = "折前订单门槛（元），为 0 时不限制金额") BigDecimal minOrderAmount,
        @NotNull @Valid @Schema(description = "满足门槛后赠送的规格和数量") PromotionItemRequest gift,
        @NotNull @Min(1) @Schema(description = "查询取得的当前规则版本") Long version) {

    public PromotionEdit edit() {
        return new PromotionEdit(name, condition.item(), minOrderAmount, gift.item());
    }
}
