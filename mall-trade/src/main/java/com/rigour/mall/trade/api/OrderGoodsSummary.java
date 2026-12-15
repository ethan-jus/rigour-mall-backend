package com.rigour.mall.trade.api;

/**
 * 用于列表的首件商品及总数量投影。
 *
 * @param orderId 订单内部 ID。
 * @param productId 首条成交商品 SPU ID。
 * @param skuId 首条成交商品 SKU ID。
 * @param productName 首条成交商品名称快照。
 * @param skuCode 首条成交商品的规格编号，历史订单未保存时为空。
 * @param quantity 该单销售行基础件数总和。
 * @param lineCount 销售商品行数。
 */
public record OrderGoodsSummary(
        long orderId,
        long productId,
        long skuId,
        String productName,
        String skuCode,
        long quantity,
        long lineCount) {}
