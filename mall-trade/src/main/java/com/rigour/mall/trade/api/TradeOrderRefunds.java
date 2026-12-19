package com.rigour.mall.trade.api;

import java.math.BigDecimal;

/** 订单独立记录原路退款进度，不改变支付放行和发货、签收状态。 */
public interface TradeOrderRefunds {
    /** paid 为原支付实收额，refunding、refunded 为全单在途、成功退款总额，单位元。 */
    record Progress(String orderNo, long version, BigDecimal paid, BigDecimal refunding, BigDecimal refunded,
                    boolean failed) {}

    /** 原路退款进度。金额分为实际成功与在途，未创建退款任务的订单不返回进度。 */
    record Snapshot(String status, BigDecimal refunding, BigDecimal refunded) {}

    /** 仅查询已经核对会员可见性的订单。 */
    Snapshot find(String orderNo);

    /** 在订单锁和财务事务内保存重新汇总的进度，返回受影响的订单数。 */
    int save(Progress progress);
}
