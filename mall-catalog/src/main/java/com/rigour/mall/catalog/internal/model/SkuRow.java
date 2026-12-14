package com.rigour.mall.catalog.internal.model;

import java.math.BigDecimal;

/**
 * 从商品库联查得到的 SKU 选品及写入投影。
 *
 * @param skuId SKU 内部主键，用于兼容货架表既有字段。
 * @param spuId 商品主档内部主键，用于兼容货架表既有字段。
 * @param productCode SKU 对应的商品主档业务编码。
 * @param productName SKU 对应的商品主档名称。
 * @param skuCode 商品库规格业务编码，用于货架关联与唯一性判断。
 * @param spec SKU 规格展示摘要，来自 catalog_sku.spec_summary。
 * @param categoryCode 商品所属的品类业务编码。
 * @param categoryName 商品所属的品类名称。
 * @param baseUnit 主档定义的基础计量单位。
 * @param baseSalePrice SKU 每个基础单位的当前售价，单位为人民币元。
 * @param defaultPackQty SKU 主档配置的每箱基础件数。
 * @param minSaleQty 商品库 SKU 配置的最小起订数量，沿用 SKU 的计量口径。
 */
public record SkuRow(
        long skuId, long spuId, String productCode, String productName, String skuCode, String spec,
        String categoryCode, String categoryName, String baseUnit, BigDecimal baseSalePrice,
        int defaultPackQty, int minSaleQty) {}
