package com.rigour.mall.trade.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 后台销售调整业务历史。
 *
 * @param source 销售改价或恢复的计价版本来源。
 * @param actorId 操作人内部员工ID。
 * @param reason 内部调整说明。
 * @param createdAt 调价时间，UTC。
 * @param versionNo 订单内递增的计价版本号。
 * @param ruleCode 调整时选用的规则编码快照。
 * @param ruleName 调整时选用的规则名称快照。
 * @param beforeRate 上一版成交倍率，历史缺失时为空。
 * @param afterRate 本版成交倍率。
 * @param beforePayableAmount 上一版应付金额，人民币元，历史缺失时为空。
 * @param afterPayableAmount 本版应付金额，人民币元。
 */
public record OrderPriceEvent(String source, Long actorId, String reason, LocalDateTime createdAt,
                              int versionNo, String ruleCode, String ruleName, BigDecimal beforeRate,
                              BigDecimal afterRate, BigDecimal beforePayableAmount, BigDecimal afterPayableAmount) {}
