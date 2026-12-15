package com.rigour.mall.trade.api;

import java.time.LocalDateTime;

/**
 * 订单客户有效签收记录。
 *
 * @param shipmentId 对应的最终发货批次 ID。
 * @param acceptedAt 签收时间，UTC。
 */
public record OrderAcceptance(
        long shipmentId,
        LocalDateTime acceptedAt) {}
