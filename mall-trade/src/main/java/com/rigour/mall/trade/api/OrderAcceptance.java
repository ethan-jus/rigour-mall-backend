package com.rigour.mall.trade.api;

import java.time.LocalDateTime;

/**
 * 订单客户有效签收记录。
 *
 * @param shipmentNo 对应的最终发货批次编号。
 * @param acceptanceNo 本批实际签收回执编号，历史记录允许为空。
 * @param acceptedAt 签收时间，UTC。
 */
public record OrderAcceptance(
        String shipmentNo,
        String acceptanceNo,
        LocalDateTime acceptedAt) {}
