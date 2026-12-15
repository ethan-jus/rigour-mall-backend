package com.rigour.mall.aftersale.api;

import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface OrderAfterSaleReads {
    /** 只读取该订单的售后与售后商品行。 */
    List<OrderAfterSaleRead> byOrder(long orderId);

    /** 批量查询仍有生效待处理售后的订单。 */
    List<Long> pendingOrders(List<Long> orderIds);
}
