package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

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
        @Schema(description = "兼容字段，与 orderStatus 一致，首次提交尚未放行时为空。", nullable = true)
        OrderFulfillmentStatus displayStatus,
        @Schema(description = "实际支付状态，提交时为待支付。")
        OrderPaymentStatus paymentStatus,
        @Schema(description = "初始应付金额（人民币元，两位小数）。")
        BigDecimal payableAmount,
        @Schema(description = "现金单付款截止时间（UTC）。")
        Instant paymentDeadlineAt,
        @Schema(description = "成交时锁定的账期编码，现金为空。")
        String termCode,
        @Schema(description = "本单独立合同编号，现金为空。")
        String contractNo,
        @Schema(description = "下一步操作。")
        CheckoutNextAction nextAction,
        @Schema(description = "结算授权状态，现金待支付为 PENDING，账期签后放行为 RELEASED，放行不代表实收。")
        String settlementAuthorizationStatus,
        @Schema(description = "实购与赠品已确定的发货仓编码，去重排序，均待分配时为空数组。重试读取原单当前仓码。")
        List<String> defaultWarehouseCodes) {}
