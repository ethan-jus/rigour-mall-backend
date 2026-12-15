package com.rigour.mall.aftersale.api;

import java.util.List;
import java.util.Map;

/**
 * 根据已授权的订单编号读取业务记录，仅未保存编号的历史记录按 ID 匹配。
 * 非空批量参数由订单 ID 映射到订单号，按本次授权的订单 ID 返回结果。
 */
public interface OrderAfterSaleReads {
    /** 只读取该订单的售后与售后商品行。 */
    List<OrderAfterSaleRead> byOrder(long orderId, String orderNo);

    /** 批量查询仍有生效待处理售后的订单。 */
    List<Long> pendingOrders(Map<Long, String> orders);

    /** 批查所有已关联售后单的订单，供后台成交资料保护。 */
    List<Long> activityOrders(Map<Long, String> orders);

}
