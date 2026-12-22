package com.rigour.mall.web.admin.promotions.dto;

import com.rigour.mall.catalog.api.promotion.PromotionDefaultEdit;
import com.rigour.mall.web.BusinessForm;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** 保存或关闭当前渠道的默认满额赠配置。 */
public final class PromotionDefaultRequest extends BusinessForm {
    @NotNull(message = "请选择是否开启默认满额赠") @Schema(description = "是否开启，关闭时保留当前配置") public Boolean enabled;
    @DecimalMin(value = "0", inclusive = false, message = "默认满额赠的金额门槛须大于 0")
    @Digits(integer = 17, fraction = 4, message = "金额门槛最多允许 17 位整数和 4 位小数")
    @Schema(description = "折前订单门槛（元），配置时大于 0，已有配置可省略") public BigDecimal minOrderAmount;
    @Valid @Schema(description = "达到默认金额门槛后的赠品，已有配置可省略") public PromotionItemRequest gift;
    @NotNull(message = "缺少版本信息，请刷新后重试") @Min(value = 0, message = "版本信息无效，请刷新后重试")
    @Schema(description = "最近查询的规则版本，首次保存或关闭前传 0") public Long version;

    /** 保留原有扩展字段，禁止手工提交服务端分配的主键或业务编号。 */
    @Override
    protected boolean acceptsExtra(String name) {
        return !"id".equals(name) && !"ruleNo".equals(name);
    }

    public PromotionDefaultEdit edit() {
        return new PromotionDefaultEdit(enabled, minOrderAmount, gift == null ? null : gift.item());
    }
}
