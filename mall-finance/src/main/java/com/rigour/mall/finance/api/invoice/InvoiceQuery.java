package com.rigour.mall.finance.api.invoice;

import com.rigour.mall.finance.api.InvoiceStatus;

/**
 * 开票查询条件。
 *
 * @param status 开票状态。
 * @param keyword 发票抬头、申请单号、关联订单号、应付单号或当前票面号码。待开进项也可匹配供应商简称。不匹配申请方编码。
 * @param businessType 业务类型。
 * @param invoiceType 票种。
 */
public record InvoiceQuery(
        InvoiceStatus status,
        String keyword,
        String businessType,
        String invoiceType) {}
