package com.rigour.mall.usecase.trade.checkout;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/** 折前门槛及一个可选赠品。 */
public record PromotionChoice(
        @Schema(description = "赠品选择编号，采用促销业务编号。")
        String selectionId,
        @Schema(description = "活动名称。")
        String ruleName,
        @Schema(description = "是否同时达到折前金额与指定商品数量。")
        boolean eligible,
        @Schema(description = "本次报价是否选用该赠品。")
        boolean selected,
        @Schema(description = "活动赠品。")
        QuotedGift gift,
        @Schema(description = "尚差折前金额（元），无金额门槛时为空。")
        BigDecimal remainingAmount,
        @Schema(description = "指定商品尚差销售单位数，无数量门槛时为空。")
        Integer remainingQty,
        @Schema(description = "指定商品门槛单位，无数量门槛时为空。")
        String unitName) {}
