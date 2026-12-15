package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * 原子保存订单新报价后的结果。
 *
 * @param adjustmentId 新报价记录编号。
 * @param pricingVersion 新业务报价版本。
 * @param payableAmount 订单新应付金额，人民币元。
 * @param discountAmount 新的订单优惠金额，人民币元。
 * @param version 新的订单并发版本。
 * @param discountRateBps 新成交倍率基点。
 * @param discountSource 新报价优惠来源。
 */
public record OrderAdjustmentResult(
        @Schema(description = "新报价记录编号。") String adjustmentId,
        @Schema(description = "新报价版本。") int pricingVersion,
        @Schema(description = "订单新应付金额，人民币元。") BigDecimal payableAmount,
        @Schema(description = "新的优惠金额，人民币元。") BigDecimal discountAmount,
        @Schema(description = "新的订单并发版本。") long version,
        @Schema(description = "新成交倍率基点。") Integer discountRateBps,
        @Schema(description = "新报价优惠来源。") String discountSource) {}
