package com.rigour.mall.trade.api;

import java.time.LocalDateTime;

/**
 * 后台销售调整业务历史。
 *
 * @param source 销售改价或恢复的计价版本来源。
 * @param actorId 操作人内部员工ID。
 * @param reason 内部调整说明。
 * @param createdAt 调价时间，UTC。
 */
public record OrderPriceEvent(String source, Long actorId, String reason, LocalDateTime createdAt) {}
