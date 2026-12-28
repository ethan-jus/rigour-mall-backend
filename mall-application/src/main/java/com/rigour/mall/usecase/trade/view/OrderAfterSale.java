package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 订单相关的售后申请摘要。
 *
 * @param afterSaleNo 售后单业务编号。
 * @param goods 来自成交快照的申请商品。
 * @param qty 申请的基础件数。
 * @param requestedType RETURN 退货或 EXCHANGE 换货。
 * @param status 根据真实售后状态的展示编码。
 * @param stage PENDING 处理中、DONE 已完成、REJECTED 已驳回。
 * @param result 真实完成的售后类型。
 * @param logistics 已记录的退回运单号。
 * @param taskNo 能唯一关联的仓配任务。
 * @param lines 本次申请分行明细，按商品类型和成交行关联。
 * @param allowedActions 当前已提供的售后操作。
 */
public record OrderAfterSale(
        @Schema(description = "售后单业务编号。") String afterSaleNo,
        @Schema(description = "来自成交快照的申请商品。") String goods,
        @Schema(description = "申请的基础件数。") int qty,
        @Schema(description = "RETURN 退货或 EXCHANGE 换货。") String requestedType,
        @Schema(description = "根据真实售后状态的展示编码。") String status,
        @Schema(description = "PENDING 处理中、DONE 已完成、REJECTED 已驳回。") String stage,
        @Schema(description = "真实完成的售后类型。") String result,
        @Schema(description = "已记录的退回运单号。") String logistics,
        @Schema(description = "能唯一关联的仓配任务。") String taskNo,
        @Schema(description = "当前已提供的售后操作。") List<String> allowedActions,
        @Schema(description = "本张售后单的各申请行，未核实的实退数量为空。") List<Line> lines) {

    public record Line(
            @Schema(description = "SALE 实购，GIFT 赠品。") String itemKind,
            @Schema(description = "成交行编号，与商品类型联合定位。") String orderItemId,
            @Schema(description = "成交名称。") String productName,
            @Schema(description = "成交规格编码。") String skuCode,
            @Schema(description = "成交规格。") String skuSpec,
            @Schema(description = "本次申请基础件数。") Integer appliedQty,
            @Schema(description = "本次实购退货已核收的基础件数，不含换货和仅退款。") Integer returnedQty,
            @Schema(description = "该售后行完成补发签收的换货基础件数，未核实为空。") Integer exchangedQty) {}
}
