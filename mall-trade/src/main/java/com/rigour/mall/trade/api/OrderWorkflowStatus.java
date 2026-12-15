package com.rigour.mall.trade.api;

/** 交易主表内部流程节点，用于操作校验和历史时间线，不作为页面的订单状态。 */
public enum OrderWorkflowStatus {
    /** 现金待支付，尚未放行。 */
    PENDING_PAY,
    /** 账期待签约，尚未放行。 */
    PENDING_SIGN,
    /** 已放行，待出库。 */
    TO_SHIP,
    /** 部分出库。 */
    PARTIAL_SHIPPED,
    /** 全部出库，等待签收。 */
    SHIPPED,
    /** 已完成。 */
    COMPLETED,
    /** 已取消。 */
    CANCELLED,
    /** 交易关闭。 */
    CLOSED
}
