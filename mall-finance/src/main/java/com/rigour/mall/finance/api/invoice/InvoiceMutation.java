package com.rigour.mall.finance.api.invoice;

/**
 * 财务写入结果。
 *
 * @param requestNo 业务申请编号。
 */
public record InvoiceMutation(
        String requestNo) {}
