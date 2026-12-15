package com.rigour.mall.catalog.api.dto;

/**
 * 十列模板的一个商品名称或规格编码匹配结果。
 *
 * @param skuCode 唯一匹配时的商品 SKU 业务编码，名称有歧义时为空。
 * @param ambiguous 商品名称是否对应多个启用规格，需要填写准确 SKU 编码。
 * @param saleProductNo 批量解析时绑定的小程序货架业务编号，尚未建档时为空。
 * @param version 解析时读取的货架版本，写入前必须重新核验，防止并发覆盖。
 */
public record ListingImportSkuResolution(String skuCode, boolean ambiguous, String saleProductNo, Long version) {}
