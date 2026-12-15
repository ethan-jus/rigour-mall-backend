package com.rigour.mall.supply.api;

import java.time.LocalDateTime;

/**
 * 订单实际出库配送记录。
 *
 * @param id 配送批次内部 ID。
 * @param shipmentNo 实际发货批次编号。
 * @param warehouseName 实际发货仓名称。
 * @param deliveryMode 保存的配送方式。
 * @param carrierName 承运商当前名称。
 * @param trackingNo 已记录运单号。
 * @param status 仓配配送状态。
 * @param shippedAt 实际发出时间，UTC。
 */
public record OrderDeliveryShipment(
        long id,
        String shipmentNo,
        String warehouseName,
        String deliveryMode,
        String carrierName,
        String trackingNo,
        String status,
        LocalDateTime shippedAt) {}
