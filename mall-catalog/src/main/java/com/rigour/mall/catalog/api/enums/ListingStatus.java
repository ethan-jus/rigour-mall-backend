package com.rigour.mall.catalog.api.enums;

/** 在售商品货架的发布生命周期状态。 */
public enum ListingStatus {
    /** 待发布。包括新建草稿和取消发布后的货架，小程序公开目录不显示。 */
    PENDING,

    /** 在售。货架已发布，品类、主档和 SKU 均有效时可在小程序公开目录选购。 */
    ON_SALE,

    /** 停售。停止小程序新的购买，后台仍可查询，并可按发布条件恢复在售。 */
    OFF_SHELF
}
