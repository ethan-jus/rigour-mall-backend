package com.rigour.mall.catalog.internal.model;

/**
 * 商品批量解析查询按原输入返回的优先匹配及候选数量。
 *
 * @param inputOrdinal 传入列表中从 1 开始的输入序号。
 * @param skuCode 按指定优先级选出的商品 SKU 业务编码。
 * @param exactSkuCode 输入是否按数据库字符集等值匹配到 SKU 编码。
 * @param candidateCount 对应输入的有效候选规格数量。
 */
public record ListingImportSkuRow(int inputOrdinal, String skuCode, boolean exactSkuCode, long candidateCount) {}
