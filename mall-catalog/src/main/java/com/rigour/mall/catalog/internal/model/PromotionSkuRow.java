package com.rigour.mall.catalog.internal.model;

/**
 * 当前有效商品规格用于促销规则校验。
 *
 * @param skuCode 商品规格的标准编码。
 * @param packQty 每整箱包含的基础件数。
 */
public record PromotionSkuRow(
        String skuCode,
        int packQty) {}
