package com.rigour.mall.finance.api.invoice;

import java.math.BigDecimal;

/**
 * 待收进项统计。已记录结算条件的应付按快照税率聚合，旧单按供应商聚合后批量解析税率。
 *
 * @param legacySupplier 仅旧应付返回供应商编号
 * @param taxRate 结算快照税率，允许为空
 * @param count 应付单数
 * @param amount 应付合计（元）
 */
public record PendingSupplierGroup(String legacySupplier, String taxRate, long count, BigDecimal amount) {}
