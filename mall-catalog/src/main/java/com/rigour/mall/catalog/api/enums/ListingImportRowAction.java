package com.rigour.mall.catalog.api.enums;

/** 已成功处理的导入行类型。 */
public enum ListingImportRowAction {
    /** 用该行有效配置新建货架。 */
    CREATED,

    /** 按文件中最近确认的版本更新原货架。 */
    UPDATED,

    /** 按配置的导入策略保持已有货架。 */
    SKIPPED
}
