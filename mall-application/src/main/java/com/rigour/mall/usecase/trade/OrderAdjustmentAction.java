package com.rigour.mall.usecase.trade;

/** 后台销售报价动作。 */
public enum OrderAdjustmentAction {
    /** 设置新的销售手动折扣。 */
    APPLY,
    /** 恢复订单最初的系统报价。 */
    RESTORE
}
