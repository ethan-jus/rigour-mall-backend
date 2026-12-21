package com.rigour.mall.web.mini.trade;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Selection;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import tools.jackson.databind.annotation.JsonDeserialize;

/** 退货试算、专用退款和通用售后共用。实签明细按基础件选择，金额、成交行和审核结论均由服务端确定。 */
@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record RefundSelection(
        @Schema(type = "string", description = "签收明细 ID，以字符串传输") @Positive long receiptId,
        @Schema(description = "申请售后的基础件数") @JsonDeserialize(using = OrderQuantityDeserializer.class)
        @NotNull @Positive Integer quantity) {
    @JsonAnySetter
    void unknown(String name, Object value) {
        throw BizException.badRequest(name, "售后明细只允许提交签收明细编号和申请数量");
    }

    public Selection selection() {
        return new Selection(receiptId, quantity);
    }
}
