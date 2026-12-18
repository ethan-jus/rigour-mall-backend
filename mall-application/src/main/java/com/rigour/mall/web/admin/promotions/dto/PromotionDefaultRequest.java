package com.rigour.mall.web.admin.promotions.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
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
        @NotNull(message = "请选择是否开启默认满额赠") @Schema(description = "是否开启，关闭时保留当前配置") Boolean enabled,
        @DecimalMin(value = "0", inclusive = false, message = "默认满额赠的金额门槛须大于 0")
        @Digits(integer = 17, fraction = 4, message = "金额门槛最多允许 17 位整数和 4 位小数")
        @Schema(description = "折前订单门槛（元），配置时大于 0，已有配置可省略") BigDecimal minOrderAmount,
        @Valid @Schema(description = "达到默认金额门槛后的赠品，已有配置可省略") PromotionItemRequest gift,
        @NotNull(message = "缺少版本信息，请刷新后重试") @Min(value = 0, message = "版本信息无效，请刷新后重试")
        @Schema(description = "最近查询的规则版本，首次保存或关闭前传 0") Long version) {

    /** 只拒绝客户端指定服务端管理的主键或编号，保留原有扩展字段兼容性。 */
    @JsonAnySetter
    void rejectAssignedNumber(String field, Object value) {
        if ("id".equals(field) || "ruleNo".equals(field)) {
            throw new IllegalArgumentException("默认买赠规则编号由服务端生成，不能自行指定");
        }
    }

    public PromotionDefaultEdit edit() {
        return new PromotionDefaultEdit(enabled, minOrderAmount, gift == null ? null : gift.item());
    }
}
