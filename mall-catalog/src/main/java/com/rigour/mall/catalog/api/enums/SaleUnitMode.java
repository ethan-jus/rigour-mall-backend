package com.rigour.mall.catalog.api.enums;

/** 货架每个售卖单位如何换算商品基础件数。 */
public enum SaleUnitMode {
    /** 单个售卖。一个售卖单位对应一个基础单位。 */
    SINGLE,

    /** 整箱售卖。一个售卖单位所含基础件数取货架的箱规。 */
    CASE
}
