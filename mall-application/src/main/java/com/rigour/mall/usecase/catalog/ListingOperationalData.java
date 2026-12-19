package com.rigour.mall.usecase.catalog;

import java.math.BigDecimal;

/**
 * 一个 SKU 的后台运营数据，来源于供应、仓库和订单表。
 *
 * @param skuCode 商品规格的业务编码。
 * @param supplierCode 商品主档默认供应商编码，缺少档案时为空。
 * @param supplierName 商品主档默认供应商名称，缺少档案时为空。
 * @param costPrice 默认供应商当前有效的基础单位报价，人民币元，缺报价时为空。
 * @param stockQuantity 启用仓库的可用基础件数，尚无库存账时为空。
 * @param stockWarning 可用总量达到或低于已配置的安全库存总量。
 * @param totalSalesQuantity 已成交或已进入履约订单行的累计订购基础件数。
 * @param netSalesQuantity 累计销量扣除原订单已完成冲减或退款的退货基础件数。
 */
public record ListingOperationalData(String skuCode, String supplierCode, String supplierName, BigDecimal costPrice,
                                     Long stockQuantity, boolean stockWarning, long totalSalesQuantity, long netSalesQuantity) {}
