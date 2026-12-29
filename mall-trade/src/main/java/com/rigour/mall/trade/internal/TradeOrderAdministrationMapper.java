package com.rigour.mall.trade.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.trade.api.AdminOrderRequestFact;
import com.rigour.mall.trade.api.ExpiringCash;
import com.rigour.mall.trade.api.OrderInitialPrice;
import com.rigour.mall.trade.api.OrderPriceApproval;
import com.rigour.mall.trade.api.OrderPriceBaseLine;
import com.rigour.mall.trade.api.OrderPriceEvent;
import com.rigour.mall.trade.api.OrderSalesAdjustment;
import com.rigour.mall.trade.internal.model.AdminOrderPriceVersion;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 后台订单操作及请求幂等写入。 */
@Mapper
interface TradeOrderAdministrationMapper extends BaseMapper<AdminOrderPriceVersion> {
    void reserveRequest(@Param("id") long id, @Param("actorId") long actorId, @Param("action") String action,
                        @Param("key") String key, @Param("hash") String hash);

    AdminOrderRequestFact request(@Param("actorId") long actorId, @Param("action") String action, @Param("key") String key);

    int completeRequest(@Param("actorId") long actorId, @Param("action") String action, @Param("key") String key,
                        @Param("response") String response);

    Long lockOrder(@Param("orderNo") String orderNo);

    List<OrderPriceBaseLine> lockPriceLines(@Param("orderId") long orderId);

    OrderInitialPrice initialPrice(@Param("orderId") long orderId);

    int adjustPrice(@Param("change") OrderSalesAdjustment change);

    int updateItems(@Param("change") OrderSalesAdjustment change);

    int retireCurrentPrice(@Param("orderId") long orderId, @Param("newId") long newId,
                           @Param("actorId") long actorId);

    LocalDateTime cashExpiryCutoff();

    List<ExpiringCash> expiredCash(@Param("after") ExpiringCash after, @Param("before") LocalDateTime before,
                                   @Param("limit") int limit);

    ExpiringCash expiredCashOrder(@Param("orderNo") String orderNo);

    int closeExpiredCash(ExpiringCash candidate);

    int logExpiry(@Param("id") long id, @Param("orderNo") String orderNo);

    int recordExpiry(@Param("id") long id, @Param("o") ExpiringCash candidate, @Param("reference") String reference);

    List<Long> fulfillmentActivityOrders(@Param("orderIds") List<Long> orderIds);

    int deleteOrder(@Param("orderId") long orderId, @Param("version") long version, @Param("actorId") long actorId);

    void recordRemoval(@Param("id") long id, @Param("orderId") long orderId, @Param("actorId") long actorId);

    List<OrderPriceApproval> priceApprovals(@Param("orderIds") List<Long> orderIds);

    List<OrderPriceEvent> priceEvents(@Param("orderId") long orderId);

    List<String> awaitingSignature(@Param("after") String after, @Param("limit") int limit);

    List<String> pendingFulfillments(@Param("after") String after, @Param("limit") int limit);

    Long lockPendingFulfillment(@Param("orderNo") String orderNo);

    int assignItems(@Param("orderNo") String orderNo, @Param("code") String code);

    int assignGifts(@Param("orderNo") String orderNo, @Param("code") String code);

    int enqueueFulfillment(@Param("id") long id, @Param("orderNo") String orderNo);

    int release(@Param("o") com.rigour.mall.trade.api.OrderHead order,
                @Param("at") java.time.LocalDateTime releasedAt);

    int logRelease(@Param("id") long id, @Param("o") com.rigour.mall.trade.api.OrderHead order,
                   @Param("occurredAt") java.time.LocalDateTime occurredAt);

    ExpiringCash lockLatePayment(@Param("orderNo") String orderNo);

    int closeLatePayment(@Param("o") ExpiringCash order);

    int logLatePayment(@Param("id") long id, @Param("orderNo") String orderNo);

    int recordLatePayment(@Param("id") long id, @Param("o") ExpiringCash order,
                          @Param("channelTxnNo") String channelTxnNo);
}
