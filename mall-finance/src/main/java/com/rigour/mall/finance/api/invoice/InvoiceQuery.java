package com.rigour.mall.finance.api.invoice;

import com.rigour.mall.finance.api.InvoiceStatus;

/**
 * 开票查询条件。
 *
 * @param status 开票状态。
 * @param keyword 抬头或编号。
 * @param businessType 业务类型。
 * @param invoiceType 票种。
 */
public record InvoiceQuery(
        InvoiceStatus status,
        String keyword,
        String businessType,
        String invoiceType) {}
