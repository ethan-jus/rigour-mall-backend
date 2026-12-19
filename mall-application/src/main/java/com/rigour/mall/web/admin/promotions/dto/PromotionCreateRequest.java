package com.rigour.mall.web.admin.promotions.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.rigour.mall.catalog.api.promotion.PromotionEdit;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * 新建一条普通买赠规则。
 *
 * @param name 可选规则名称，省略时按条件规格生成。
 * @param condition 需要购买的条件规格和数量。
 * @param minOrderAmount 折前订单门槛（元），为 0 时不限制金额。
 * @param gift 满足门槛后赠送的规格和数量。
 */
public record PromotionCreateRequest(
        @Size(max = 120, message = "规则名称不能超过 120 个字符") @Schema(description = "可选规则名称，省略时按条件规格生成") String name,
        @NotNull(message = "请选择条件商品") @Valid
        @Schema(description = "需要购买的条件规格和数量") PromotionItemRequest condition,
        @NotNull(message = "请填写订单金额门槛，不限金额请填 0") @DecimalMin(value = "0", message = "订单金额门槛不能为负数")
        @Digits(integer = 17, fraction = 4, message = "金额门槛最多允许 17 位整数和 4 位小数")
        @Schema(description = "折前订单门槛（元），为 0 时不限制金额") BigDecimal minOrderAmount,
        @NotNull(message = "请选择赠送商品") @Valid
        @Schema(description = "满足门槛后赠送的规格和数量") PromotionItemRequest gift) {

    /** 只拒绝客户端指定服务端管理的主键或编号，保留原有扩展字段兼容性。 */
    @JsonAnySetter
    void rejectAssignedNumber(String field, Object value) {
        if ("id".equals(field) || "ruleNo".equals(field)) {
            throw new IllegalArgumentException("买赠规则编号由服务端生成，不能自行指定");
        }
    }

    public PromotionEdit edit() {
        return new PromotionEdit(name, condition.item(), minOrderAmount, gift.item());
    }
}
