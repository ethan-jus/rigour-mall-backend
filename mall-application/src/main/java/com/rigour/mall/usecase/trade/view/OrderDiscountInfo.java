package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 只读订单详情的折扣能力提示。
 *
 * @param eligible 当前订单模块是否能修改折扣。
 * @param canRestore 本次是否可以还原折扣。
 * @param reason 相关操作未接入时的原因。
 * @param options 未提供折扣写入口时为空。
 */
public record OrderDiscountInfo(
        @Schema(description = "当前订单模块是否能修改折扣。") boolean eligible,
        @Schema(description = "本次是否可以还原折扣。") boolean canRestore,
        @Schema(description = "相关操作未接入时的原因。") String reason,
        @Schema(description = "未提供折扣写入口时为空。") List<String> options) {}
