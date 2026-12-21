package com.rigour.mall.finance.api.invoice;

import java.math.BigDecimal;

/**
 * 明确标记待开且未收到有效进项票的应付事实。仅供财务查询，不生成发票申请或分摊。
 *
 * @param id 应付主键，供分批读取
 * @param payableNo 应付单号
 * @param supplierCode 供应商编号
 * @param amount 按进项票登记口径读取的应付金额（元）
 * @param termsRecorded 是否已有结算条件快照
 * @param invoiceType 快照中的供应商票种编码
 * @param taxRate 快照中的税率
 * @param version 应付版本
 * @param closed 是否已关闭
 */
public record PendingSupplierInvoice(
        long id,
        String payableNo,
        String supplierCode,
        BigDecimal amount,
        boolean termsRecorded,
        String invoiceType,
        String taxRate,
        long version,
        boolean closed) {}
