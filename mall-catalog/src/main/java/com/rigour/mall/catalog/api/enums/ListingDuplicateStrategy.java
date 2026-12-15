package com.rigour.mall.catalog.api.enums;

/** 在售商品 Excel 内重复 SKU 和已有货架的处理策略。 */
public enum ListingDuplicateStrategy {
    /** 文件内保留首行，SKU 已有货架时跳过该行。 */
    SKIP,

    /** 文件内保留末行，新增并更新模式下按解析时版本或原 SKU 模板中的版本覆盖已有货架。 */
    OVERWRITE
}
