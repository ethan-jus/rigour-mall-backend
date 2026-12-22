package com.rigour.mall.trade.api;

import java.time.LocalDateTime;

/**
 * 交易状态流转记录。
 *
 * @param toStatus 流转后的物理交易状态。
 * @param operatorType 用户、员工或系统。
 * @param operatorId 操作人内部 ID。
 * @param remark 已记录的流转说明。
 * @param occurredAt 事件时间，UTC。
 * @param miniCheckout 小程序提交凭据与本次买家建单事件相符。
 */
public record OrderReadEvent(
        String toStatus,
        String operatorType,
        Long operatorId,
        String remark,
        LocalDateTime occurredAt,
        boolean miniCheckout) {}
