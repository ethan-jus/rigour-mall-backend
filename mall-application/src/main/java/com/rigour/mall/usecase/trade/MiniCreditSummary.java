package com.rigour.mall.usecase.trade;

/**
 * 账期订单卡片。按可见订单跨页统计，已取消及全额冲减未收款订单不计入两个支付页签。
 * @param unpaidCount 待支付账期订单数
 * @param paidCount 已支付账期订单数
 * @param overdueCount 已放行、签约和账款一致且已逾期的未结订单数，不含异常或待核销流水
 * @param dueSoonCount 提醒期内、未到期的可提醒订单数，不含今天到期
 * @param dueTodayCount 北京时间今天到期的有效未结订单数，关闭提醒时仍统计
 */
public record MiniCreditSummary(long unpaidCount, long paidCount, long overdueCount,
                                long dueSoonCount, long dueTodayCount) {}
