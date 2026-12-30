package com.rigour.mall.credit.api;

import java.math.BigDecimal;
import java.util.List;

/** 供小程序下单用例核验账期资格及档位。 */
public interface CheckoutCredit {
    /** 按已授权的俱乐部编号批查启用的账期，无有效配置返回空列表。 */
    List<CreditConditions> options(String clubCode);

    /**
     * 读取已启用档位，提交时复核独立停用状态并锁定配置。
     *
     * @param clubCode 已校验的采购俱乐部业务编号。
     * @param termCode 请求的账期档位编码。
     * @param lock 提交时为 true，普通预结算为 false。
     * @return 当前有效的条件，任一项目未配置或无效时为空。
     */
    CreditConditions conditions(String clubCode, String termCode, boolean lock);

    /** 仅在旧单放行事务内核验下单时真实预占的俱乐部、金额和账户，不重新套用最新档位。 */
    boolean lockReservation(String orderNo, String clubCode, BigDecimal amount);
}
