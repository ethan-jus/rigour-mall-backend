package com.rigour.mall.usecase.trade.view;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 订单支付、应收和退款事实。
 *
 * @param paymentStatus 订单支付或结清状态。
 * @param financialStatus CONFIRMED 有核验到账，NOT_CONFIRMED 暂无。
 * @param dueAt 现金支付截止时间或账期到期日换算的时间。
 * @param refundStatus 当前有记录的退款状态。
 * @param refundNo 最新退款业务编号。
 * @param refunds 本单逐笔退款，最新在前。
 * @param refundedAmount 已成功退款合计。
 * @param refundingAmount 退款中金额。
 * @param netReceivedAmount 实收减已成功退款。
 */
public record OrderPayment(
        @Schema(description = "订单支付或结清状态。") String paymentStatus,
        @Schema(description = "CONFIRMED 有核验到账，NOT_CONFIRMED 暂无。") String financialStatus,
        @Schema(description = "现金支付截止时间或账期到期日换算的时间。") Instant dueAt,
        @Schema(description = "核验通过的现金支付时间或账期足额实收时间。仅签署或冲减时为空。") Instant paidAt,
        @Schema(description = "当前有记录的退款状态。") String refundStatus,
        @Schema(description = "最新退款业务编号。") String refundNo,
        @Schema(description = "本单退款记录，订单查看权限内只读，最新在前。") List<Refund> refunds,
        @Schema(description = "累计已退金额，仅计成功回执。无法核定时为空。") BigDecimal refundedAmount,
        @Schema(description = "退款中金额，尚未扣减净实收。无法核定时为空。") BigDecimal refundingAmount,
        @Schema(description = "净实收，按本单原实收减已成功退款，不含红冲和应收冲减。无法核定时为空。") BigDecimal netReceivedAmount) {

    /** 无退款时合计为零。原支付无法核对时只标明金额待核，不披露被过滤的流水。 */
    @JsonProperty("refundAmountUnverified")
    @Schema(description = "本单存在无法核实的退款金额。为真时已退金额和净实收均待核。")
    public boolean refundAmountUnverified() {
        return refundedAmount == null;
    }

    /** 只有渠道或财务核实成功的记录才可计入实退。 */
    @Schema(name = "SalesOrderRefund")
    public record Refund(
            @Schema(description = "商户退款单号。") String refundNo,
            @Schema(description = "同一订单下关联的售后单号，无关联时为空。") String afterSaleNo,
            @Schema(description = "本笔退款金额。") BigDecimal amount,
            @Schema(description = "币种，如 CNY。") String currency,
            @Schema(description = "退款状态。", allowableValues = {"PROCESSING", "SUCCESS", "FAILED"}) String status,
            @Schema(description = "已成功退款的实际到账时间，UTC。") Instant refundedAt) {}
}
