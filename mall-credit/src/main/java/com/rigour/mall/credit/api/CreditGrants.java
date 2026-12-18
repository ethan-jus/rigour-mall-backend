package com.rigour.mall.credit.api;

import java.math.BigDecimal;

/** 仅供已核实俱乐部及授信审批结果的内部业务调用，禁止下单时自行授信。 */
public interface CreditGrants {
    /**
     * 在审批通过的事务中首次开户；已开户拒绝重开，冻结或关闭的账户也不能重置。
     *
     * @param clubCode 已核验的俱乐部业务编号
     * @param approvedLimit 审批指定金额，元；为空才使用当前默认授信额
     * @param actorId 审批操作员
     * @return 新账户的实际授信额，元
     */
    BigDecimal openApproved(String clubCode, BigDecimal approvedLimit, long actorId);
}
