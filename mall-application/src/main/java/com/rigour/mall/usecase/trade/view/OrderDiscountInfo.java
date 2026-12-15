package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/**
 * 只读订单详情的折扣能力提示。
 *
 * @param eligible 当前订单是否可以设置销售折扣。
 * @param canRestore 本次是否可以还原折扣。
 * @param reason 相关操作未接入时的原因。
 * @param originalPayableAmount 可以恢复时最初锁定的应付金额，人民币元。
 * @param options 可选择的销售折扣和应付预览。
 */
public record OrderDiscountInfo(
        @Schema(description = "当前订单是否可以设置销售折扣。") boolean eligible,
        @Schema(description = "本次是否可以还原折扣。") boolean canRestore,
        @Schema(description = "相关操作未接入时的原因。") String reason,
        @Schema(description = "可选择的销售折扣和应付预览。") List<OrderDiscountOption> options,
        @Schema(description = "可以恢复时最初锁定的应付金额，人民币元。") BigDecimal originalPayableAmount) {}
