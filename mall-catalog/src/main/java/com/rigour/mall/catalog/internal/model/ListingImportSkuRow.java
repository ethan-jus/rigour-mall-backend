package com.rigour.mall.catalog.internal.model;

/**
 * 商品批量解析查询按原输入返回的优先匹配及候选数量。
 *
 * @param inputOrdinal 传入列表中从 1 开始的输入序号。
 * @param skuCode 按指定优先级选出的商品 SKU 业务编码。
 * @param exactSkuCode 输入是否按数据库字符集等值匹配到 SKU 编码。
 * @param candidateCount 对应输入的不同规格数，停用的同名规格只参与歧义校验。
 * @param saleProductNo 批量解析时绑定的小程序货架业务编号，尚未建档时为空。
 * @param version 解析时读取的货架版本，写入前必须重新核验，防止并发覆盖。
 */
public record ListingImportSkuRow(int inputOrdinal, String skuCode, boolean exactSkuCode, long candidateCount,
                                  String saleProductNo, Long version) {}
