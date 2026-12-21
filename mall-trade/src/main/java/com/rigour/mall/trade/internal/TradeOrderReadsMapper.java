package com.rigour.mall.trade.internal;

import com.rigour.mall.trade.api.OrderAcceptance;
import com.rigour.mall.trade.api.OrderAddress;
import com.rigour.mall.trade.api.OrderDefaultWarehouse;
import com.rigour.mall.trade.api.OrderGoodsSummary;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderReadEvent;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface TradeOrderReadsMapper extends TradeOrderReads {
    @Override
    List<GiftTerms> giftTerms(@Param("orderNo") String orderNo);

    @Override
    List<PendingShipmentLine> pendingShipmentLines(@Param("orderNo") String orderNo,
                                                   @Param("shipmentNos") List<String> shipmentNos);

    @Override
    List<String> creditOrders(@Param("orderNos") List<String> orderNos);

    @Override
    List<OrderHead> heads(@Param("orderNos") List<String> orderNos);

    @Override
    List<OrderPaymentCandidate> paymentCandidates(@Param("filters") OrderReadFilters filters,
                                                  @Param("before") LocalDateTime before,
                                                  @Param("beforeId") long beforeId, @Param("size") int size);

    @Override
    OrderHead find(@Param("orderNo") String orderNo);

    @Override
    List<OrderGoodsSummary> goods(@Param("orderIds") List<Long> orderIds);

    @Override
    List<OrderDefaultWarehouse> defaultWarehouses(@Param("orderNos") List<String> orderNos);

    @Override
    List<OrderReadLine> linesByOrders(@Param("orderIds") List<Long> orderIds);

    @Override
    List<OrderSaleLine> saleLines(@Param("orderIds") List<Long> orderIds);

    @Override
    OrderAddress address(@Param("orderId") long orderId);

    @Override
    List<OrderReadEvent> events(@Param("orderId") long orderId);

    @Override
    List<DeliveryReceipt> deliveryReceipts(@Param("orderNos") List<String> orderNos);

    @Override
    List<OrderAcceptance> acceptances(@Param("orderId") long orderId);

    @Override
    long buyerOrderCount(@Param("userNo") String userNo);
}
