package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.trade.api.OrderDisplayStatus;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

/** 首次提交产生的订单凭据，重试返回相同内容。 */
public record SubmittedOrder(
        @Schema(description = "销售订单编号，DD 前缀加十进制正雪花 ID。", example = "DD126160017817604097")
        String orderNo,
        @Schema(description = "首次建单的业务版本。")
        long version,
        @Schema(description = "初始成交价格版本。")
        int pricingVersion,
        @Schema(description = "尚未放行时履约状态为空。", nullable = true)
        OrderFulfillmentStatus orderStatus,
        @Schema(description = "现金待支付，账期待签约授权。")
        OrderDisplayStatus displayStatus,
        @Schema(description = "实际支付状态，提交时为未支付。")
        OrderPaymentStatus paymentStatus,
        @Schema(description = "初始应付金额（人民币元，两位小数）。")
        BigDecimal payableAmount,
        @Schema(description = "现金单付款截止时间（UTC）。")
        Instant paymentDeadlineAt,
        @Schema(description = "成交时锁定的账期编码，现金为空。")
        String termCode,
        @Schema(description = "本单待签合同编号，现金为空。")
        String contractNo,
        @Schema(description = "下一步操作。")
        CheckoutNextAction nextAction,
        @Schema(description = "结算授权状态，建单时为 PENDING 待授权。")
        String settlementAuthorizationStatus) {}
