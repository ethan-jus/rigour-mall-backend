package com.rigour.mall.credit.api;

import java.math.BigDecimal;

/** 退货冲减未结账期，仅释放尚未核销的原占额，不改变合同和到期日。 */
public interface ReturnCredits {
    /** @param clubCode 预占时的俱乐部业务编号
     * @param reserved 最初占用金额（元）
     * @param released 累计释放金额，包含收款和退货调整（元） */
    record Hold(String clubCode, BigDecimal reserved, BigDecimal released) {}

    /** 查询指定订单的授信预占，完全没有预占历史时返回空。加锁查询须由外层发起事务。 */
    Hold find(String orderNo, boolean lock);

    /** 结案前锁定并核对本次冲减的原始占额释放凭据，不补写历史流水。 */
    void verifyRelease(String orderNo, String afterSaleNo, BigDecimal amount);

    /** 在原退货事务内释放本次已核实的退货金额（元），同一售后单只允许登记一次。 */
    void release(String orderNo, String afterSaleNo, BigDecimal amount);
}
