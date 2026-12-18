package com.rigour.mall.usecase.trade.view;

import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * 订单详情的概要。
 *
 * @param orderNo 订单业务编号。
 * @param createdAt 下单时间，UTC。
 * @param sourceName 有可验证来源时的订单渠道名称。
 * @param orderType 下单主体类型，PERSONAL 个人、CLUB 俱乐部。
 * @param orderTypeName 订单业务类型的兼容中文名称。
 * @param displayStatus 订单履约四态的兼容字段，与 orderStatus 一致。
 * @param settlementMode CASH 现金或 CREDIT 账期结算。
 * @param termCode 原订单账期档位编码。
 * @param creditDays 下单时冻结的账期天数。
 * @param allowedActions 当前可执行的操作。
 * @param version 订单当前并发版本。
 * @param orderStatus 订单履约四态，未放行、取消和关闭时为空。
 * @param closedAt 取消或关闭时间，UTC。
 * @param paymentStatus 实际还款或现金支付状态。
 * @param paymentStage 现金结算或账期授权放行的订单分组。
 * @param paymentWarning 付款核对提示，包含合同、收款、渠道异常与退款情况，没有提示时为空。
 */
public record OrderOverview(
        @Schema(description = "已保存的订单业务编号。新销售单使用 DD 加十进制雪花 ID，历史单返回原编号。",
                example = "DD126160017817604097") String orderNo,
        @Schema(description = "下单时间，UTC。") Instant createdAt,
        @Schema(description = "有可验证来源时的订单渠道名称。") String sourceName,
        @Schema(description = "下单主体类型，PERSONAL 个人、CLUB 俱乐部。",
                allowableValues = {"PERSONAL", "CLUB"}) String orderType,
        @Schema(description = "订单业务类型的兼容中文名称。") String orderTypeName,
        @Schema(description = "订单履约四态的兼容字段，与 orderStatus 一致。", nullable = true,
                implementation = OrderFulfillmentStatus.class) String displayStatus,
        @Schema(description = "CASH 现金或 CREDIT 账期结算。") String settlementMode,
        @Schema(description = "原订单账期档位编码，COD 表示货到付款。") String termCode,
        @Schema(description = "按北京时间下单日起算的账期天数。") Integer creditDays,
        @Schema(description = "当前可执行的操作。") List<String> allowedActions,
        @Schema(description = "订单当前并发版本。") long version,
        @Schema(description = "订单履约四态，未放行、取消和关闭时为空。", nullable = true)
        OrderFulfillmentStatus orderStatus,
        @Schema(description = "取消或关闭时间，UTC。") Instant closedAt,
        @Schema(description = "支付字典状态，账期签约不等于结清。",
                implementation = com.rigour.mall.trade.api.OrderPaymentStatus.class) String paymentStatus,
        @Schema(description = "现金结算或账期授权放行的订单分组。") String paymentStage,
        @Schema(description = "付款核对提示。保留原支付状态，独立说明合同、收款、渠道异常及退款情况。", nullable = true)
        String paymentWarning) {}
