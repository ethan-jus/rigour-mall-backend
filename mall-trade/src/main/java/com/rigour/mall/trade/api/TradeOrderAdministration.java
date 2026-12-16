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

    /** 按单号游标分批查询本轮已放行、尚未获仓储确认的订单。 */
    List<String> pendingFulfillments(String after, int limit);

    /** 在接单事务内锁定待推凭据和有效待出库订单，已被处理或占用时返回空。 */
    Long lockPendingFulfillment(String orderNo);

    /** 锁定有效待推订单后，仅为未发货且尚未分仓的实购、赠品明细补齐总部仓，返回更新总行数。 */
    int assignMissingWarehouses(String orderNo, String warehouseCode);

    /** 首次放行时按原交易状态、版本及报价条件更新，和状态日志、待推凭据原子提交。 */
    void release(OrderHead order, java.time.LocalDateTime releasedAt);
}
