package com.rigour.mall.catalog.api.dto;

/**
 * 十列模板的一个商品名称或规格编码匹配结果。
 *
 * @param skuCode 唯一匹配时的商品 SKU 业务编码，名称有歧义时为空。
 * @param ambiguous 商品名称是否对应多个启用规格，需要填写准确 SKU 编码。
 */
public record ListingImportSkuResolution(String skuCode, boolean ambiguous) {}
