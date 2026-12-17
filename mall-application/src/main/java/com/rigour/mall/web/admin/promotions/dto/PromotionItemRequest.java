package com.rigour.mall.web.admin.promotions.dto;

import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.catalog.api.promotion.PromotionItemInput;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 设置条件商品或赠品的请求。
 *
 * @param skuCode 有效的 SKU 业务编码。
 * @param quantity 按所选单位填写的正整数数量。
 * @param unitMode 数量单位，SINGLE 按件，CASE 按箱。
 */
public record PromotionItemRequest(
        @NotBlank(message = "商品规格不能为空") @Size(max = 64, message = "规格编码不能超过 64 个字符")
        @Schema(description = "有效的 SKU 业务编码") String skuCode,
        @NotNull(message = "数量不能为空") @Min(value = 1, message = "数量须为正整数")
        @Schema(description = "按所选单位填写的正整数数量") Integer quantity,
        @NotNull(message = "数量单位不能为空") @Schema(description = "数量单位，SINGLE 按件，CASE 按箱") SaleUnitMode unitMode) {

    public PromotionItemInput item() {
        return new PromotionItemInput(skuCode, quantity, unitMode);
    }
}
