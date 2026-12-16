package com.rigour.mall.finance.api.ledger;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 订单事务内维护应收，调用方已锁定订单并校验操作权限。 */
public interface OrderReceivables {
    /** 首次提交生成唯一应收。个人订单无俱乐部编码，现金订单无到期日。 */
    String open(String orderNo, String clubCode, BigDecimal amount, LocalDate dueDate);

    /** 未发起支付的现金单调价，须核对原价。历史订单未建应收时不补造单据。 */
    void reprice(String orderNo, String clubCode, BigDecimal previous, BigDecimal amount, long actorId);

    /** 未成交现金单软删时一并关闭未发生资金往来的应收。 */
    void close(String orderNo, String clubCode, BigDecimal previous, Long actorId);
}
