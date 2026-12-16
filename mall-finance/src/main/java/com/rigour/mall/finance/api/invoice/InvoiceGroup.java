package com.rigour.mall.finance.api.invoice;

import java.math.BigDecimal;

/**
 * 按业务类型与税率汇总。
 *
 * @param businessType 业务类型。
 * @param taxRate 税率。
 * @param count 数量。
 * @param amount 含税金额（元）。
 */
public record InvoiceGroup(
        String businessType,
        String taxRate,
        long count,
        BigDecimal amount) {}
