package com.rigour.mall.web.mini.trade;

import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Selection;
import com.rigour.mall.web.BusinessForm;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import tools.jackson.databind.annotation.JsonDeserialize;

/** 退货试算、专用退款和通用售后共用。实签明细按基础件选择，金额、成交行和审核结论均由服务端确定。 */
@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public final class RefundSelection extends BusinessForm {
    @Schema(type = "string", description = "签收明细 ID，以字符串传输", requiredMode = Schema.RequiredMode.REQUIRED)
    @Positive
    public long receiptId;

    @Schema(description = "申请售后的基础件数")
    @JsonDeserialize(using = OrderQuantityDeserializer.class)
    @NotNull @Positive
    public Integer quantity;

    public Selection selection() {
        checkFields(TradeError.RETURN_ITEM_FIELD_INVALID);
        return new Selection(receiptId, quantity);
    }
}
