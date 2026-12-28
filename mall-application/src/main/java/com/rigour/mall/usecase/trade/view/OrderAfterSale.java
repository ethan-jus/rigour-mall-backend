package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * 订单相关的售后申请摘要。
 *
 * @param afterSaleNo 售后单业务编号。
 * @param goods 来自成交快照的申请商品。
 * @param qty 申请的基础件数。
 * @param requestedType RETURN 退货或 EXCHANGE 换货。
 * @param status 根据真实售后状态的展示编码。
 * @param stage PENDING 处理中、DONE 已完成、REJECTED 已驳回。已取消时为空，以 status=CANCELED 为准。
 * @param result 真实完成的售后类型。
 * @param logistics 已记录的退回运单号。
 * @param taskNo 能唯一关联的仓配任务。
 * @param lines 本次申请分行明细，按商品类型和成交行关联。
 * @param workflowStatus 售后原始状态，区分已批准、退回中、核收中和已取消。
 * @param shipping 本申请的交接事件，与原订单物流分别展示。
 * @param allowedActions 当前已提供的售后操作。
 */
public record OrderAfterSale(
        @Schema(description = "售后单业务编号。") String afterSaleNo,
        @Schema(description = "来自成交快照的申请商品。") String goods,
        @Schema(description = "申请的基础件数。") int qty,
        @Schema(description = "RETURN 退货或 EXCHANGE 换货。") String requestedType,
        @Schema(description = "根据真实售后状态的展示编码。") String status,
        @Schema(description = "PENDING 处理中、DONE 已完成、REJECTED 已驳回。已取消时为空，以 status=CANCELED 为准。") String stage,
        @Schema(description = "真实完成的售后类型。") String result,
        @Schema(description = "已记录的退回运单号。") String logistics,
        @Schema(description = "能唯一关联的仓配任务。") String taskNo,
        @Schema(description = "当前已提供的售后操作。") List<String> allowedActions,
        @Schema(description = "售后单原始处理状态。") String workflowStatus,
        @Schema(description = "本申请实际登记的退回、换货补发及签收。") List<Shipping> shipping,
        @Schema(description = "本张售后单的各申请行，未核实的实退数量为空。") List<Line> lines) {

    public record Shipping(
            @Schema(description = "RETURN_SHIP 退回，EXCHANGE_SHIP 补发，EXCHANGE_RECEIPT 补发签收。") String eventType,
            @Schema(description = "商品类型，整单退回登记时为空。") String itemKind,
            @Schema(description = "原订单行号，与商品类型联合使用。") String orderItemId,
            @Schema(description = "交接方式 PICKUP 取货、SELF 自送、EXPRESS 快递。") String mode,
            @Schema(description = "本次快递的承运商。") String carrier,
            @Schema(description = "本次快递单号。") String trackingNo,
            @Schema(description = "本次登记时间，UTC。") Instant occurredAt) {}

    public record Line(
            @Schema(description = "SALE 实购，GIFT 赠品。") String itemKind,
            @Schema(description = "成交行编号，与商品类型联合定位。") String orderItemId,
            @Schema(description = "成交名称。") String productName,
            @Schema(description = "成交规格编码。") String skuCode,
            @Schema(description = "成交规格。") String skuSpec,
            @Schema(description = "本次申请基础件数。") Integer appliedQty,
            @Schema(description = "本次实购退货已核收的基础件数，不含换货和仅退款。") Integer returnedQty,
            @Schema(description = "差异待核实时仓库累计实收的基础数量，不计实退或实换。") Integer differenceReceivedQty,
            @Schema(description = "该售后行完成补发签收的换货基础件数，未核实为空。") Integer exchangedQty) {}
}
