package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * 订单成交金额及实际财务汇总。
 *
 * @param goodsAmount 商品原价总计，人民币元。
 * @param discountAmount 订单优惠金额，人民币元。
 * @param freightAmount 独立运费金额，基线无记录时为空。
 * @param receivedAmount 已核实的实际收款（元）。确认未付款超时关闭为零，无法核定时为空。
 * @param payableAmount 应付金额，人民币元。
 * @param outstandingAmount 应收剩余金额，人民币元。
 */
public record OrderAmounts(
        @Schema(description = "商品原价总计，人民币元。") BigDecimal goodsAmount,
        @Schema(description = "订单优惠金额，人民币元。") BigDecimal discountAmount,
        @Schema(description = "独立运费金额，基线无记录时为空。") BigDecimal freightAmount,
        @Schema(description = "已核实的实际收款（元）。确认未付款超时关闭为零，无法核定时为空。") BigDecimal receivedAmount,
        @Schema(description = "应付金额，人民币元。") BigDecimal payableAmount,
        @Schema(description = "应收剩余金额，人民币元。") BigDecimal outstandingAmount) {}
