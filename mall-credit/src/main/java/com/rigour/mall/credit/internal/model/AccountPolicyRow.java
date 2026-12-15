package com.rigour.mall.credit.internal.model;

import java.math.BigDecimal;

/**
 * 预警主档。
 *
 * @param version 乐观锁版本。
 * @param cashDiscount 运营参考折数。
 * @param accountLimit 默认俱乐部额度，元。
 * @param remindDays 提前提醒天数。
 */
public record AccountPolicyRow(
        int version,
        BigDecimal cashDiscount,
        BigDecimal accountLimit,
        int remindDays) {}
