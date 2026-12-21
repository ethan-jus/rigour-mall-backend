package com.rigour.mall.usecase.catalog;

/**
 * 后台货架供应商筛选项。
 *
 * @param supplierCode 档案中的供应商业务编码，用于筛选。
 * @param supplierName 档案中的供应商全称，用于显示。
 * @param supplierShortName 档案中的简称，未维护时为空。
 */
public record ListingSupplierOption(String supplierCode, String supplierName, String supplierShortName) {}
