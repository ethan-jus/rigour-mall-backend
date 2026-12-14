package com.rigour.mall.catalog.internal.model;

import com.rigour.mall.catalog.api.enums.SaleUnitMode;

/**
 * 商品规格和角色换算写入参数。
 *
 * @param id 新的商品明细主键。
 * @param ruleNo 归属规则业务编号。
 * @param role 门槛商品或赠品角色。
 * @param skuCode 商品规格业务编码。
 * @param quantity 按规则所选单位计算的数量。
 * @param unitMode 单件或整箱。
 * @param packQty 每个规则单位对应的基础件数。
 * @param actorId 执行写入的账号主键。
 */
public record PromotionLineInsert(
        long id,
        String ruleNo,
        String role,
        String skuCode,
        int quantity,
        SaleUnitMode unitMode,
        int packQty,
        long actorId) {}
