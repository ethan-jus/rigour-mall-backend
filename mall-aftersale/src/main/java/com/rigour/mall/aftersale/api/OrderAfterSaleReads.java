package com.rigour.mall.aftersale.api;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 根据已授权的订单编号读取业务记录。
 * 非空批量参数由订单 ID 映射到订单号，按本次授权的订单 ID 返回结果。
 */
public interface OrderAfterSaleReads {
    /** 只读取该订单的售后与售后商品行。 */
    List<OrderAfterSaleRead> byOrder(String orderNo);

    /** 仅返回本单买家的退回、换货补发和补发签收事件，时间为 UTC。 */
    List<ShippingEvent> shipping(String orderNo, String userNo);

    record ShippingEvent(String afterSaleNo, String eventType, String itemKind, Long orderItemId,
                         String mode, String carrier, String trackingNo, LocalDateTime occurredAt) {}

    /** 批量查询仍有生效待处理售后的订单。 */
    List<Long> pendingOrders(Map<Long, String> orders);

    /** 批查所有已关联售后单的订单，供后台成交资料保护。 */
    List<Long> activityOrders(Map<Long, String> orders);

}
