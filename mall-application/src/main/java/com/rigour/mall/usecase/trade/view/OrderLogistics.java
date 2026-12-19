package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * 订单实际履约与客户签收信息。
 *
 * @param routeName 按发货仓与收货人快照组装的路线。可唯一核对仓库资料时补充总部仓或城市仓，缺少仓库信息时为空。
 * @param flowNo 可关联时的流向业务单号。
 * @param signStatus WAITING 待签收、PART_SIGNED 部分签收、SIGNED 已签收。订单结束且无回执时为空。
 * @param signedAt 完整签收后最后一次有效签收时间。
 * @param signatureNo 仅一批且整单签收时返回该批签收回执编号，多批按配送节点查看。
 * @param legs 实际记录支持的配送节点。
 * @param taskNo 唯一履约任务时返回任务编号。
 * @param warehouseNames 合并履约任务和各商品、赠品行的发货仓，包含未发完的默认仓，按名称去重。
 * @param handlerName 已记录的经办人。
 * @param autoSignHours 订单冻结的自动签收小时数。
 */
public record OrderLogistics(
        @Schema(description = "按发货仓与收货人快照组装的路线。可唯一核对仓库资料时补充总部仓或城市仓，缺少仓库信息时为空。") String routeName,
        @Schema(description = "可关联时的流向业务单号。") String flowNo,
        @Schema(description = "WAITING 待签收、PART_SIGNED 部分签收、SIGNED 已签收。订单结束且无回执时为空。", nullable = true) String signStatus,
        @Schema(description = "完整签收后最后一次有效签收时间。") Instant signedAt,
        @Schema(description = "仅一批且整单签收时返回该批签收回执编号，多批按配送节点查看。") String signatureNo,
        @Schema(description = "实际记录支持的配送节点。") List<OrderLogisticsLeg> legs,
        @Schema(description = "唯一履约任务时返回任务编号。") String taskNo,
        @Schema(description = "合并履约任务和各商品、赠品行的发货仓，包含未发完的默认仓，按名称去重。") List<String> warehouseNames,
        @Schema(description = "已记录的经办人。") String handlerName,
        @Schema(description = "订单冻结的自动签收小时数。") Integer autoSignHours) {}
