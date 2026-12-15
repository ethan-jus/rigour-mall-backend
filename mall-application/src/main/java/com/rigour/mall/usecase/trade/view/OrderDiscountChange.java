package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * 订单销售折扣的一次变更，按当时的计价版本展示。
 *
 * @param operator 登录员工姓名，账号缺失时为空。
 * @param action 操作类型，SALES_ADJUST 设置折扣，SALES_RESTORE 恢复原价方案。
 * @param occurredAt 生效时间，UTC。
 * @param beforeRateBps 调整前成交倍率基点，历史缺失时为空。
 * @param afterRateBps 调整后成交倍率基点。
 * @param beforePayableAmount 调整前应付金额，人民币元，历史缺失时为空。
 * @param afterPayableAmount 调整后应付金额，人民币元。
 */
public record OrderDiscountChange(
        @Schema(description = "登录员工姓名，账号缺失时为空。") String operator,
        @Schema(description = "操作类型，SALES_ADJUST 设置折扣，SALES_RESTORE 恢复原价方案。") String action,
        @Schema(description = "生效时间，UTC。") Instant occurredAt,
        @Schema(description = "调整前成交倍率基点，历史缺失时为空。") Integer beforeRateBps,
        @Schema(description = "调整后成交倍率基点。") Integer afterRateBps,
        @Schema(description = "调整前应付金额，人民币元，历史缺失时为空。") BigDecimal beforePayableAmount,
        @Schema(description = "调整后应付金额，人民币元。") BigDecimal afterPayableAmount) {}
