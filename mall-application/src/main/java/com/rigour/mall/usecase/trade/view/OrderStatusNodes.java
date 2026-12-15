package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 已知流程和附属服务节点。
 *
 * @param currentNodeName 交易当前状态名称。
 * @param orderSteps 订单流转节点。
 * @param serviceSteps 已关联服务节点。
 */
public record OrderStatusNodes(
        @Schema(description = "交易当前状态名称。") String currentNodeName,
        @Schema(description = "订单流转节点。") List<OrderTimelineNode> orderSteps,
        @Schema(description = "已关联服务节点。") List<OrderTimelineNode> serviceSteps) {}
