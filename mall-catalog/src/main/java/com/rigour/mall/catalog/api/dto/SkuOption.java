package com.rigour.mall.catalog.api.dto;

import java.math.BigDecimal;

/**
 * 后台选品时供运营选择的一个可用 SKU。
 *
 * @param productCode SKU 所属商品主档的业务编码。
 * @param productName SKU 所属商品主档的名称。
 * @param skuCode 商品库规格的唯一业务编码，用于绑定货架。
 * @param spec 商品库维护的规格展示摘要，例如颜色或尺寸。
 * @param categoryCode 商品主档所属品类的业务编码。
 * @param categoryName 商品主档所属品类的名称。
 * @param baseUnit 商品主档的基础计量单位，例如件。
 * @param baseSalePrice 当前 SKU 每个基础单位的标价，单位为人民币元。
 * @param defaultPackQty 商品库 SKU 建议的整箱基础件数，用于预填货架箱规。
 * @param minSaleQty 商品库 SKU 配置的最小起订数量，沿用 SKU 的计量口径。
 */
public record SkuOption(
        String productCode, String productName, String skuCode, String spec, String categoryCode,
        String categoryName, String baseUnit, BigDecimal baseSalePrice, int defaultPackQty,
        int minSaleQty) {}
