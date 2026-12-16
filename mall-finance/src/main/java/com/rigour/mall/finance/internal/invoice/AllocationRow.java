package com.rigour.mall.finance.internal.invoice;

import java.math.BigDecimal;

/**
 * 批量分摊写入行。
 *
 * @param id 主键。
 * @param requestNo 申请号。
 * @param orderNo 订单号。
 * @param amount 本单开票金额。
 */
public record AllocationRow(
        long id,
        String requestNo,
        String orderNo,
        BigDecimal amount) {}
