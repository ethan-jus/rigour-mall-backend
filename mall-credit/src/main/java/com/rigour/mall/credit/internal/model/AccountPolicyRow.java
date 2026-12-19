package com.rigour.mall.credit.internal.model;

import java.math.BigDecimal;

/**
 * @param version 运营配置版本
 * @param cashDiscountEnabled 是否参与现金自动择优
 * @param cashDiscount 基础现金折数
 * @param accountLimit 默认授信额（元）
 * @param remindDays 到期前提醒天数
 * @param defaultTermCode 默认档位编码
 * @param riskBasis 风控依据，逾期或账龄
 * @param basisConfirmed 已确认口径
 * @param stageOneDays 跟进阈值
 * @param stageTwoDays 管控阈值
 */
public record AccountPolicyRow(long version, boolean cashDiscountEnabled, BigDecimal cashDiscount, BigDecimal accountLimit, int remindDays,
        String defaultTermCode, String riskBasis, boolean basisConfirmed, int stageOneDays, int stageTwoDays) {}
