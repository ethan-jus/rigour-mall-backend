package com.rigour.mall.catalog.api.enums;

/** 小程序商品列表的公开排序规则。 */
public enum CatalogSort {
    /** 按货架展示顺序从小到大排列，展示顺序相同则内部货架 ID 较大的在前。 */
    DEFAULT,

    /** 按每售卖单位标价从低到高排列，同价时沿用默认展示顺序。 */
    PRICE_ASC
}
