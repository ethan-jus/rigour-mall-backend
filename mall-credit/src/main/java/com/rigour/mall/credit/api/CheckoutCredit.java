package com.rigour.mall.credit.api;

import java.math.BigDecimal;
import java.util.List;

/** 供小程序下单用例核验档位、可用授信并预占本单额度。 */
public interface CheckoutCredit {
    /** 按已授权的俱乐部编号批查启用的账期与有效额度（首次使用只试算默认值），无有效配置返回空列表，不锁定或占用额度。 */
    List<CreditConditions> options(String clubCode);

    /**
     * 读取已启用档位和俱乐部可用额度，提交时锁定生效配置及已有额度记录。
     *
     * @param clubCode 已校验的采购俱乐部业务编号。
     * @param termCode 请求的账期档位编码。
     * @param lock 提交时为 true，普通预结算为 false。
     * @return 当前有效的条件，任一项目未配置或无效时为空。
     */
    CreditConditions conditions(String clubCode, String termCode, boolean lock);

    /**
     * 仅在负责人核验和签约成功的建单事务中建立首单额度、增加占用，并写入一笔预占及额度流水；不足时整个订单失败。
     *
     * @param conditions 下单事务已锁定并校验的额度条件。
     * @param orderNo 新建的销售订单业务编号。
     * @param amount 本单占用额，人民币元。
     */
    void reserve(CreditConditions conditions, String orderNo, BigDecimal amount);

    /** 在放行事务内核验下单时真实预占的俱乐部、金额和账户，不重新套用最新档位。 */
    boolean lockReservation(String orderNo, String clubCode, BigDecimal amount);
}
