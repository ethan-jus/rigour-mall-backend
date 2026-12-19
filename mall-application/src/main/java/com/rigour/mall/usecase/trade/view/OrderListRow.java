package com.rigour.mall.usecase.trade.view;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 订单列表行。
 *
 * @param orderNo 订单业务编号。
 * @param createdAt 下单时间，UTC。
 * @param clubName 俱乐部当前名称，个人单为空。
 * @param buyerName 商城用户当前昵称。
 * @param goods 首件商品以及销售行的件数和行数。
 * @param goodsAmount 商品未优惠总额，人民币元。
 * @param settlementMode CASH 现金或 CREDIT 账期结算。
 * @param discountRateBps 当前优惠倍率基点。
 * @param discountSource NONE 无折扣、CASH_DEFAULT 系统现金折扣、SALES_OVERRIDE 销售调整。
 * @param payableAmount 订单应付金额，人民币元。
 * @param warehouseNames 按订单汇总已接单的发货仓和未发完的商品、赠品默认仓，去重展示。无有效任务仓时显示全部默认仓。
 * @param displayStatus 订单履约四态的兼容字段，与 orderStatus 一致。
 * @param invoiceStatus NOT_APPLIED 未申请、PENDING 待开票、ISSUED 已开票。
 * @param allowedActions 当前接口支持的动作。
 * @param version 订单当前并发版本。
 * @param orderStatus 订单履约四态，未放行、取消和关闭时为空。
 * @param closedAt 取消或关闭时间，UTC。
 * @param paymentStatus 实际还款或现金支付状态。
 * @param paymentStage 现金结算或账期授权放行的订单分组。
 * @param termCode 成交锁定的账期档位。
 * @param creditDays 成交锁定的账期自然日数。
 * @param dueDate 财务应收或有效合同的账期到期日。
 * @param pendingReviewCount 本订单待审核售后单数，无售后查看权限时为空。
 * @param paymentWarning 付款核对提示，包含合同、收款、渠道异常与退款情况，没有提示时为空。
 */
public record OrderListRow(
        @Schema(description = "已保存的订单业务编号。新销售单使用 DD 加十进制雪花 ID，历史单返回原编号。",
                example = "DD126160017817604097") String orderNo,
        @Schema(description = "下单时间，UTC。") Instant createdAt,
        @Schema(description = "俱乐部当前名称，个人单为空。") String clubName,
        @Schema(description = "商城用户当前昵称。") String buyerName,
        @Schema(description = "首件商品以及销售行的件数和行数。") OrderGoods goods,
        @Schema(description = "商品未优惠总额，人民币元。") BigDecimal goodsAmount,
        @Schema(description = "CASH 现金或 CREDIT 账期结算。") String settlementMode,
        @Schema(description = "当前优惠倍率基点。") Integer discountRateBps,
        @Schema(description = "NONE 无折扣、CASH_DEFAULT 系统现金折扣、SALES_OVERRIDE 销售调整。") String discountSource,
        @Schema(description = "订单应付金额，人民币元。") BigDecimal payableAmount,
        @Schema(description = "按订单汇总已接单的发货仓和未发完的商品、赠品默认仓，去重展示。无有效任务仓时显示全部默认仓。") List<String> warehouseNames,
        @Schema(description = "订单履约四态的兼容字段，与 orderStatus 一致。", nullable = true,
                implementation = OrderFulfillmentStatus.class) String displayStatus,
        @Schema(description = "NOT_APPLIED 未申请、PENDING 待开票、ISSUED 已开票。", requiredMode = Schema.RequiredMode.REQUIRED)
        InvoiceStatus invoiceStatus,
        @Schema(description = "当前接口支持的动作。") List<String> allowedActions,
        @Schema(description = "订单当前并发版本。") long version,
        @Schema(description = "订单履约四态，未放行、取消和关闭时为空。", nullable = true)
        OrderFulfillmentStatus orderStatus,
        @Schema(description = "取消或关闭时间，UTC。") Instant closedAt,
        @Schema(description = "支付字典状态，账期签约不等于结清。",
                implementation = com.rigour.mall.trade.api.OrderPaymentStatus.class) String paymentStatus,
        @Schema(description = "现金结算或账期授权放行的订单分组。") String paymentStage,
        @Schema(description = "成交锁定的账期档位，现金单为空。") String termCode,
        @Schema(description = "成交锁定的账期自然日数。") Integer creditDays,
        @Schema(description = "按北京时间的账期到期日期，优先采用真实财务应收日期。") LocalDate dueDate,
        @Schema(description = "待审核的售后单数，每张申请只计一次，无售后查看权限时为空。") Integer pendingReviewCount,
        @Schema(description = "付款核对提示。保留原支付状态，独立说明合同、收款、渠道异常及退款情况。", nullable = true)
        String paymentWarning) {}
