package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** 授权后台订单详情的实时仓储进度，不能据此变更订单状态。 */
public record OrderFulfillmentView(
        @Schema(description = "仓库阶段，依次为未接单、等待备货、待出库、部分出库、已出库、已撤销。",
                allowableValues = {"NOT_STARTED", "WAITING_STOCK", "READY_TO_SHIP", "PARTIAL_SHIPPED", "SHIPPED", "CANCELLED"})
        String stage,
        @Schema(description = "公共字典 trade_fulfillment_stage 的阶段名称。") String stageLabel,
        @Schema(description = "本单全部成交行的进度，仓库未接单或整单撤销时为空列表。") List<OrderFulfillmentLine> lines) {

    /** 销售和赠品行即使编号相同也分别展示，各数量均为基础件。 */
    public record OrderFulfillmentLine(
            @Schema(description = "SALE 实购，GIFT 赠品。", allowableValues = {"SALE", "GIFT"}) String itemKind,
            @Schema(description = "订单行主键的十进制字符串，与行类型一起定位。") String lineId,
            @Schema(description = "成交时的商品名称。") String productName,
            @Schema(description = "成交时的规格编号。") String skuCode,
            @Schema(description = "仓库履约任务编号。") String taskNo,
            @Schema(description = "实际履约仓编码。") String warehouseCode,
            @Schema(description = "实际履约仓名称，无法查到时为空。", nullable = true) String warehouseName,
            @Schema(description = "订单行总件数。") int quantity,
            @Schema(description = "仍在预占的件数。") int reservedQty,
            @Schema(description = "等待补占的件数。") int shortageQty,
            @Schema(description = "累计实发件数。") int shippedQty,
            @Schema(description = "关联的加急备货单号，未关联或无全局备货权限时为空。", nullable = true) String urgentPlanNo,
            @Schema(description = "可查看详情的加急计划 ID，十进制字符串。无入口时为空。", nullable = true) String urgentPlanId,
            @Schema(description = "加急计划只读详情入口 stock-plans 或 arrivals，与计划 ID 同时返回。点击后仍须通过详情鉴权。",
                    pattern = "^(stock-plans|arrivals)$", nullable = true) String urgentPlanView) {}
}
