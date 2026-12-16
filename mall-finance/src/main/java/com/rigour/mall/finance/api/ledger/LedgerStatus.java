package com.rigour.mall.finance.api.ledger;

/** 应收、应付账款的结算进度。展示名称分别取两套财务字典。 */
public enum LedgerStatus {
    /** 待收款或待付款。 */
    OPEN,
    /** 已有部分核销或部分付款。 */
    PARTIAL_PAID,
    /** 已全额核销或付清。 */
    PAID,
    /** 业务已关闭，禁止继续登记。 */
    CLOSED
}
