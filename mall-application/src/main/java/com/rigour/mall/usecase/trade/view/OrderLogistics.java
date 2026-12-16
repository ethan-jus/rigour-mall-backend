package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * 订单实际履约与客户签收信息。
 *
 * @param routeName 依据实际仓库与收货快照组装的路线。
 * @param flowNo 可关联时的流向业务单号。
 * @param signStatus WAITING 待签收、PART_SIGNED 部分签收、SIGNED 已签收。
 * @param signedAt 完整签收后最后一次有效签收时间。
 * @param signatureNo 可关联时的签收台账号。
 * @param legs 实际记录支持的配送节点。
 * @param taskNo 唯一履约任务时返回任务编号。
 * @param warehouseNames 履约任务发货仓名称，暂无任务时显示各明细发货仓。
 * @param handlerName 已记录的经办人。
 * @param autoSignHours 订单冻结的自动签收小时数。
 */
public record OrderLogistics(
        @Schema(description = "依据实际仓库与收货快照组装的路线。") String routeName,
        @Schema(description = "可关联时的流向业务单号。") String flowNo,
        @Schema(description = "WAITING 待签收、PART_SIGNED 部分签收、SIGNED 已签收。") String signStatus,
        @Schema(description = "完整签收后最后一次有效签收时间。") Instant signedAt,
        @Schema(description = "可关联时的签收台账号。") String signatureNo,
        @Schema(description = "实际记录支持的配送节点。") List<OrderLogisticsLeg> legs,
        @Schema(description = "唯一履约任务时返回任务编号。") String taskNo,
        @Schema(description = "履约任务发货仓名称，暂无任务时显示各明细发货仓。") List<String> warehouseNames,
        @Schema(description = "已记录的经办人。") String handlerName,
        @Schema(description = "订单冻结的自动签收小时数。") Integer autoSignHours) {}
