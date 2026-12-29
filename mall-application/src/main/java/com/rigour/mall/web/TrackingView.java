package com.rigour.mall.web;

import com.rigour.mall.supply.api.Logistics;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

@Schema(description = "承运商轨迹，不代表客户或仓库验收结果")
public record TrackingView(
        @Schema(description = "订阅状态", allowableValues = {"PENDING", "ACTIVE", "POLL_ONLY", "CLOSED", "UNAVAILABLE"})
        String subscription,
        @Schema(description = "物流状态，尚无轨迹时为空", example = "IN_TRANSIT") String state,
        @Schema(description = "最近成功同步时间，UTC") Instant syncedAt,
        @Schema(description = "承运商签收节点时间，UTC") Instant signedAt,
        @Schema(description = "轨迹节点，时间倒序") List<TrackingNode> nodes,
        @Schema(description = "未支持或同步失败时的提示") String message) {

    public record TrackingNode(@Schema(description = "节点时间，UTC") String time,
                               @Schema(description = "承运商描述，保留明确的快递员及客服电话，其他手机号保留前三位和后四位，中间四位以星号遮蔽") String context) {}

    public static TrackingView of(Logistics.Trace trace) {
        return new TrackingView(trace.subscription(), trace.state(), trace.syncedAt(), trace.signedAt(),
                trace.nodes().stream().map(node -> new TrackingNode(node.time(), node.context())).toList(),
                trace.message());
    }
}
