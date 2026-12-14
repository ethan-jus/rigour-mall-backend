package com.rigour.mall.catalog.api.promotion;

/** 活动在当前渠道的生效状态。 */
public enum PromotionRuleStatus {
    /** 未生效，保存或取消生效后的状态。 */
    DRAFT,
    /** 已生效，可用于后续订单赠品计算。 */
    ACTIVE,
    /** 已停用，默认配置保留但暂停启用。 */
    DISABLED
}
