package com.rigour.mall.supply.api;

/**
 * 按业务编码读取供应商结算档案，只提供财务账款所需字段。
 *
 * @param supplierCode 供应商编号。
 * @param name 供应商全称。
 * @param shortName 供应商简称。
 * @param settlementMode 结算方式字典编码。
 * @param taxRate 税率字典编码。
 * @param invoiceType 供应商进项票类型字典编码。
 */
public record LedgerSupplier(
        String supplierCode,
        String name,
        String shortName,
        String settlementMode,
        String taxRate,
        String invoiceType) {}
