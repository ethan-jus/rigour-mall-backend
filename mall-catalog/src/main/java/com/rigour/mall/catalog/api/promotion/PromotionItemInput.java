package com.rigour.mall.catalog.api.promotion;

import com.rigour.mall.catalog.api.enums.SaleUnitMode;

/**
 * 保存规则时选择的一个商品规格和买赠数量。
 *
 * @param skuCode 商品 SKU 业务编码。
 * @param quantity 按所选销售单位填写的正整数数量。
 * @param unitMode 按基础单位或整箱计算。
 */
public record PromotionItemInput(
        String skuCode,
        int quantity,
        SaleUnitMode unitMode) {}
