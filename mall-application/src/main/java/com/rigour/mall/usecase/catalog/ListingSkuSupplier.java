package com.rigour.mall.usecase.catalog;

/**
 * 在售编辑选品所需的默认供应商名称。
 *
 * @param skuCode 商品规格的业务编码。
 * @param supplierName 对应商品主档默认供应商的当前名称。
 */
record ListingSkuSupplier(String skuCode, String supplierName) {}
