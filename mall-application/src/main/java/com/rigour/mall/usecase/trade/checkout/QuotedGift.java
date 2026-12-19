package com.rigour.mall.usecase.trade.checkout;

import io.swagger.v3.oas.annotations.media.Schema;

/** 可随单领取的赠品。 */
public record QuotedGift(
        @Schema(description = "赠品规格编码。")
        String skuCode,
        @Schema(description = "赠品名称。")
        String productName,
        @Schema(description = "赠送的销售单位数量。")
        int quantity,
        @Schema(description = "赠品销售单位。")
        String unitName,
        @Schema(description = "赠品规格。")
        String skuSpec,
        @Schema(description = "每个赠送单位包含的基础件数。")
        int packQty,
        @Schema(description = "赠品基础单位名称。")
        String baseUnit) {}
