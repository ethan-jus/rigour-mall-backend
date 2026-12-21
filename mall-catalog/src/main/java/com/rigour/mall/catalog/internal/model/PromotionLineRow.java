package com.rigour.mall.catalog.internal.model;

import com.rigour.mall.catalog.api.enums.SaleUnitMode;

/**
 * 当前有效买赠明细与商品主档的展示信息。
 *
 * @param ruleNo 促销规则业务编号。
 * @param itemRole 明细在买赠中的商品角色。
 * @param skuCode 商品规格业务编码。
 * @param productName 当前商品名称。
 * @param quantity 所选单位的购买或赠送数量。
 * @param unitMode 保存配置使用的销售单位。
 * @param baseUnit 商品基本计量单位。
 * @param packQty 当前生效的基础件数换算，缺失规格时仅展示历史配置。
 * @param available 当前规格、品类和换算数量能否参与买赠。
 * @param conditionListed 条件商品是否有对客可见的货架，仅供提示。赠品无此要求，返回空。
 */
public record PromotionLineRow(
        String ruleNo,
        String itemRole,
        String skuCode,
        String productName,
        int quantity,
        SaleUnitMode unitMode,
        String baseUnit,
        int packQty,
        boolean available,
        Boolean conditionListed) {}
