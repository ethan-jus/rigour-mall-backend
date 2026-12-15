package com.rigour.mall.catalog.api.dto;

import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import java.math.BigDecimal;

/**
 * 可售且启用的商品主档和一个启用规格。没有启用规格时仍返回主档，规格相关列为空。
 *
 * @param productCode 商品主档编码，同一商品的多个规格按此编号归组。
 * @param productName 商品名称。
 * @param categoryCode 所属品类编码。
 * @param categoryName 所属品类名称，品类失效时为空。
 * @param categoryEnabled 品类是否允许新增货架，发布时还需校验整个品类路径。
 * @param supplierCode 主档指定的默认供应商编码。
 * @param supplierName 默认供应商名称，未设置或已删除时为空。
 * @param baseUnit 基础计量单位。
 * @param description 主档商品描述。
 * @param imageKey 主档效果图对象键，返回前需校验公桶范围。
 * @param skuCode 启用规格编码，保存货架时与商品编码一起校验。
 * @param spec 规格说明。
 * @param baseSalePrice 每个基础单位的销售价格，单位为元。
 * @param defaultPackQty 默认每箱所含基础单位数。
 * @param minSaleQty 规格最小起订量。
 * @param saleUnitMode 规格的默认售卖方式。
 * @param alreadyListed 该规格是否已有未删除的小程序货架记录，包括待发布与停售。
 */
public record SaleableProductRow(
        String productCode, String productName, String categoryCode, String categoryName,
        boolean categoryEnabled, String supplierCode, String supplierName, String baseUnit,
        String description, String imageKey, String skuCode, String spec, BigDecimal baseSalePrice,
        Integer defaultPackQty, Integer minSaleQty, SaleUnitMode saleUnitMode, boolean alreadyListed) {}
