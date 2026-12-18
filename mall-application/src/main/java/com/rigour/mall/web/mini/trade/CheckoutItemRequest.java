package com.rigour.mall.web.mini.trade;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/** 只接收购买意向，成交价格由当前货架及促销决定。 */
public record CheckoutItemRequest(
        @Schema(description = "商品目录 defaultOffer.offerId，当前为在售编号。")
        @NotBlank(message = "请选择在售商品") @Size(max = 40, message = "在售商品编号不能超过 40 个字符") String offerId,
        @Schema(description = "与该货架匹配的 SKU 业务编码。")
        @NotBlank(message = "请选择商品规格") @Size(max = 64, message = "商品规格编码不能超过 64 个字符") String skuCode,
        @Schema(description = "购买的销售单位数，按箱销售时填写箱数。")
        @JsonDeserialize(using = OrderQuantityDeserializer.class)
        @NotNull(message = "请填写购买数量") @Min(value = 1, message = "购买数量至少为 1")
        @Max(value = 1000000, message = "购买数量不能超过 1000000") Integer quantity) {}
