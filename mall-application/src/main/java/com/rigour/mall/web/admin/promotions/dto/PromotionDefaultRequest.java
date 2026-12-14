package com.rigour.mall.web.admin.promotions.dto;

import com.rigour.mall.catalog.api.promotion.PromotionDefaultEdit;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * 保存或关闭当前渠道的默认满额赠配置。
 *
 * @param enabled 是否开启，关闭时保留当前配置。
 * @param minOrderAmount 折前订单门槛（元），配置时大于 0，已有配置可省略。
 * @param gift 达到默认金额门槛后的赠品，已有配置可省略。
 * @param version 最近查询的规则版本，首次保存或关闭前传 0。
 */
public record PromotionDefaultRequest(
        @NotNull @Schema(description = "是否开启，关闭时保留当前配置") Boolean enabled,
        @DecimalMin(value = "0", inclusive = false) @Digits(integer = 17, fraction = 4) @Schema(description = "折前订单门槛（元），配置时大于 0，已有配置可省略") BigDecimal minOrderAmount,
        @Valid @Schema(description = "达到默认金额门槛后的赠品，已有配置可省略") PromotionItemRequest gift,
        @NotNull @Min(0) @Schema(description = "最近查询的规则版本，首次保存或关闭前传 0") Long version) {

    public PromotionDefaultEdit edit() {
        return new PromotionDefaultEdit(enabled, minOrderAmount, gift == null ? null : gift.item());
    }
}
