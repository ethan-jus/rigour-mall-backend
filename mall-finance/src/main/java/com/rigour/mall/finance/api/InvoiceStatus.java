package com.rigour.mall.finance.api;

/** 以有效申请和未红冲蓝字发票为依据的对外开票状态。没有开票事实时返回空值。 */
public enum InvoiceStatus {
    /** 待开票，含审核中和待补充资料的申请。 */
    PENDING,
    /** 已开票，关联本订单的蓝字发票已正式开具且未被红冲。 */
    ISSUED
}
