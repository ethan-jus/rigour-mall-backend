package com.rigour.mall.trade.api;

/**
 * 用于列表的首件商品及总数量投影。
 *
 * @param orderId 订单内部 ID。
 * @param productName 首条成交商品名称快照。
 * @param skuCode 首条成交商品的规格编号。
 * @param quantity 该单销售行基础件数总和。
 * @param lineCount 销售商品行数。
 * @param baseUnitSnapshot 首条成交行的基础单位。
 * @param categoryNameSnapshot 首条成交行的品类名称。
 */
public record OrderGoodsSummary(
        long orderId,
        String productName,
        String skuCode,
        long quantity,
        long lineCount,
        String baseUnitSnapshot,
        String categoryNameSnapshot) {}
