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
        @Schema(description = "当前已提供的售后操作。") List<String> allowedActions) {}
