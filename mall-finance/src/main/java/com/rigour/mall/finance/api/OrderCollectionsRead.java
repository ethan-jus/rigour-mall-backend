package com.rigour.mall.finance.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 当前订单的账期应收实况。
 *
 * @param receivableAmount 原始应收金额，人民币元。
 * @param adjustedAmount 已登记调减金额，人民币元。
 * @param receivedAmount 已有效核销收款，人民币元。
 * @param dueDate 应收到期日。
 */
public record OrderCollectionsRead(
        BigDecimal receivableAmount,
        BigDecimal adjustedAmount,
        BigDecimal receivedAmount,
        LocalDate dueDate) {}
