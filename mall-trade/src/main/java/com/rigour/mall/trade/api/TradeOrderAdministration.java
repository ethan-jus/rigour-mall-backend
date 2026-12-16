package com.rigour.mall.trade.api;

import java.util.List;

/** 交易域对后台订单操作开放的持久化接口。 */
public interface TradeOrderAdministration {
    /** 占用后台写入幂等键并读取首次成功结果，需要外层事务。 */
    AdminOrderRequestFact reserveRequest(long actorId, String action, String key, String hash);

    /** 在同一事务保存安全响应以供重放。 */
    void completeRequest(long actorId, String action, String key, String response);

    /** 锁定尚未删除的订单，未查到时为空。 */
    Long lockOrder(String orderNo);

    /** 锁定此单的销售商品并读取能够追溯的折前金额。 */
    List<OrderPriceBaseLine> lockPriceLines(long orderId);

    /** 读取本单首次建单冻结的价格。 */
    OrderInitialPrice initialPrice(long orderId);

    /** 保存销售调整或恢复操作及新报价，返回新增记录ID。 */
    long adjustPrice(OrderSalesAdjustment adjustment);

    /** 对通过业务保护的未成交订单关闭并逻辑删除。 */
    void delete(long orderId, long version, long actorId);

    /** 按当前授权订单批查已实际发生的签收或发货行事实。 */
    List<Long> activityOrders(List<Long> orderIds);

    /** 查询该订单已落库的后台折扣调整。 */
    List<OrderPriceEvent> priceEvents(long orderId);

    /** 按订单号游标批量读取未放行的账期订单号，供已签约通知补偿。 */
    List<String> awaitingSignature(String after, int limit);

    /** 在订单锁及仓库接单事务内按原交易状态、版本及报价条件放行并记录状态。 */
    void release(OrderHead order, java.time.LocalDateTime releasedAt);
}
