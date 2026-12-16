package com.rigour.mall.finance.api.invoice;

import java.math.BigDecimal;

/**
 * 申请与订单的开票分摊。
 *
 * @param requestNo 申请单编号。
 * @param orderNo 订单编号。
 * @param amount 本单占用金额（元）。
 */
public record InvoiceAllocation(
        String requestNo,
        String orderNo,
        BigDecimal amount) {}
