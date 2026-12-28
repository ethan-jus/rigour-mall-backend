package com.rigour.mall.credit.api;

import java.math.BigDecimal;
import java.util.List;

/** 财务确认整单收齐后，在原核销事务中按订单关闭尚未释放的授信占用。 */
public interface CreditRepayments {
    /** 返回实际释放的订单数。原本未占额的历史订单不补造流水。 */
    int release(List<Payment> payments, long actor);

    /** 微信自动核销沿用系统审计身份，不冒用员工。 */
    void releaseAutomatic(Payment payment);

    /**
     * @param orderNo 已核销的销售订单号
     * @param clubCode 下单俱乐部编码
     * @param receivableNo 已结清应收单号，也是这次还款流水的业务编号
     * @param payable 原订单应付金额，用于校验最初的占用
     * @param received 本次确认净收款金额，内部调减后可能低于原应付
     */
    record Payment(String orderNo, String clubCode, String receivableNo, BigDecimal payable, BigDecimal received) {}
}
