package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * 已保存的实际配送节点。
 *
 * @param legType 实际客户配送用 CUSTOMER_DELIVERY。
 * @param fromName 发货仓名称。
 * @param toName 收货快照中的收货人。
 * @param status 实际配送批次状态编码。
 * @param statusName 实际配送状态的兼容中文名称。
 * @param deliveryMethod 已保存的快递配送或自送方式。
 * @param carrierName 承运商名称。
 * @param trackingNo 实际运单号。
 * @param outboundAt 发出时间，UTC。
 * @param arrivedAt 实际到仓时间，缺记录为空。
 * @param signedAt 签收确认时间，UTC。
 * @param shipmentNo 配送批次业务编号。
 * @param acceptanceNo 本批有效签收回执编号，未签收或历史缺号时为空。
 */
public record OrderLogisticsLeg(
        @Schema(description = "实际客户配送用 CUSTOMER_DELIVERY。") String legType,
        @Schema(description = "发货仓名称。") String fromName,
        @Schema(description = "收货快照中的收货人。") String toName,
        @Schema(description = "配送状态，SHIPPED 已发货、DELIVERED 已送达、ACCEPTED 已签收、EXCEPTION 配送异常。",
                allowableValues = {"SHIPPED", "DELIVERED", "ACCEPTED", "EXCEPTION"}) String status,
        @Schema(description = "实际配送状态的兼容中文名称。") String statusName,
        @Schema(description = "已保存的快递配送或自送方式。") String deliveryMethod,
        @Schema(description = "承运商名称。") String carrierName,
        @Schema(description = "实际运单号。") String trackingNo,
        @Schema(description = "发出时间，UTC。") Instant outboundAt,
        @Schema(description = "实际到仓时间，缺记录为空。") Instant arrivedAt,
        @Schema(description = "签收确认时间，UTC。") Instant signedAt,
        @Schema(description = "配送批次业务编号。") String shipmentNo,
        @Schema(description = "本批有效签收回执编号，未签收或历史缺号时为空。") String acceptanceNo) {}
