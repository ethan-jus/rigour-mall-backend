package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * 成交或服务的时间节点。
 *
 * @param title 按事实或当前状态生成的节点名。
 * @param status DONE 已确证或 CURRENT 当前。
 * @param occurredAt 记录的发生时间。
 * @param summary 已记录的业务说明。
 * @param actorName 可追溯的事件操作人。
 */
public record OrderTimelineNode(
        @Schema(description = "按事实或当前状态生成的节点名。") String title,
        @Schema(description = "DONE 已确证或 CURRENT 当前。") String status,
        @Schema(description = "记录的发生时间。") Instant occurredAt,
        @Schema(description = "已记录的业务说明。") String summary,
        @Schema(description = "可追溯的事件操作人。") String actorName) {}
