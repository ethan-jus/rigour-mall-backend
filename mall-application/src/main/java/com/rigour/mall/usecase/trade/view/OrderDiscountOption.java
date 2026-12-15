package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * 当前订单可选择的单一销售折扣。
 *
 * @param rateBps 折扣成交倍率基点。
 * @param ruleId 命中的现金折扣规则ID。
 * @param ruleName 命中的规则名称。
 * @param previewPayableAmount 应付总额预览，人民币元。
 * @param ruleCode 命中的现金折扣规则编码。
 * @param minOrderAmount 按折前商品金额计算的最低门槛，人民币元。
 */
public record OrderDiscountOption(
        @Schema(description = "折扣成交倍率基点。") int rateBps,
        @Schema(description = "命中的现金折扣规则ID。") String ruleId,
        @Schema(description = "命中的规则名称。") String ruleName,
        @Schema(description = "应付总额预览，人民币元。") BigDecimal previewPayableAmount,
        @Schema(description = "命中的现金折扣规则编码。") String ruleCode,
        @Schema(description = "按折前商品金额计算的最低门槛，人民币元。") BigDecimal minOrderAmount) {}
