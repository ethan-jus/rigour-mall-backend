package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * 已保存的实际配送节点。
 *
 * @param legType 实际客户配送用 CUSTOMER_DELIVERY。
 * @param fromName 发货仓名称。
 * @param toName 收货快照中的收货人。
 * @param statusName 实际配送状态说明。
 * @param deliveryMethod 已保存的快递配送或自送方式。
 * @param carrierName 承运商名称。
 * @param trackingNo 实际运单号。
 * @param outboundAt 发出时间，UTC。
 * @param arrivedAt 实际到仓时间，缺记录为空。
 * @param signedAt 签收确认时间，UTC。
 * @param shipmentNo 配送批次业务编号。
 */
public record OrderLogisticsLeg(
        @Schema(description = "实际客户配送用 CUSTOMER_DELIVERY。") String legType,
        @Schema(description = "发货仓名称。") String fromName,
        @Schema(description = "收货快照中的收货人。") String toName,
        @Schema(description = "实际配送状态说明。") String statusName,
        @Schema(description = "已保存的快递配送或自送方式。") String deliveryMethod,
        @Schema(description = "承运商名称。") String carrierName,
        @Schema(description = "实际运单号。") String trackingNo,
        @Schema(description = "发出时间，UTC。") Instant outboundAt,
        @Schema(description = "实际到仓时间，缺记录为空。") Instant arrivedAt,
        @Schema(description = "签收确认时间，UTC。") Instant signedAt,
        @Schema(description = "配送批次业务编号。") String shipmentNo) {}
