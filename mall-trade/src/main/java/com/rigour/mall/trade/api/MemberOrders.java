package com.rigour.mall.trade.api;

import java.time.LocalDateTime;
import java.util.List;

/** 小程序会员订单。采购者与有效负责人可见范围由应用层核验，任何空范围不返回数据。 */
public interface MemberOrders {
    /** 以本人或负责门店限定业务单，按下单时间和主键游标读取。 */
    List<OrderPaymentCandidate> candidates(String userNo, List<String> managedClubs, OrderReadFilters filters,
                                           LocalDateTime before, long beforeId, int size);

    /** 已锁定本人订单，按版本和原状态取消或记录催发货，写入客户操作记录。 */
    void record(String orderNo, long version, String userNo, long buyerId, OrderWorkflowStatus from, boolean cancel);
}
