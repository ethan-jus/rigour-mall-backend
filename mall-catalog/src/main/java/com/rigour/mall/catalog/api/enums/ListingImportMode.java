package com.rigour.mall.catalog.api.enums;

/** 在售商品导入允许的写入范围。 */
public enum ListingImportMode {
    /** 仅新增未占用 SKU 的货架，已有货架保持原值。 */
    CREATE_ONLY,

    /** 新增货架，并按重复处理策略决定是否更新已有货架。 */
    CREATE_OR_UPDATE
}
