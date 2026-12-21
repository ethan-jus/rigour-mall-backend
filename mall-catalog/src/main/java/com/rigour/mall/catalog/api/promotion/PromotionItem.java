package com.rigour.mall.catalog.api.promotion;

import com.rigour.mall.catalog.api.enums.SaleUnitMode;

/**
 * 规则商品及保存时使用的箱规快照。
 *
 * @param skuCode 商品 SKU 业务编码。
 * @param productName 商品名称。
 * @param quantity 按所选销售单位填写的数量。
 * @param unitMode 按基础单位或整箱计算。
 * @param baseUnit 商品基础计量单位。
 * @param packQty 每个规则单位所含的基础件数。
 * @param available 当前规格、品类和换算数量能否参与买赠。
 */
public record PromotionItem(
        String skuCode,
        String productName,
        int quantity,
        SaleUnitMode unitMode,
        String baseUnit,
        int packQty,
        boolean available) {}
