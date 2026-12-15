package com.rigour.mall.trade.internal;

import com.rigour.mall.trade.api.OrderAcceptance;
import com.rigour.mall.trade.api.OrderAddress;
import com.rigour.mall.trade.api.OrderGoodsSummary;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderReadEvent;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.OrderReadStats;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface TradeOrderReadsMapper extends TradeOrderReads {
    @Override
    List<OrderHead> page(@Param("filters") OrderReadFilters filters, @Param("offset") long offset, @Param("size") int size);

    @Override
    OrderReadStats stats(@Param("filters") OrderReadFilters filters);

    @Override
    List<OrderHead> scan(@Param("filters") OrderReadFilters filters, @Param("before") LocalDateTime before,
                         @Param("beforeId") long beforeId, @Param("size") int size);

    @Override
    OrderHead find(@Param("orderNo") String orderNo);

    @Override
    List<OrderGoodsSummary> goods(@Param("orderIds") List<Long> orderIds);

    @Override
    List<OrderReadLine> lines(@Param("orderId") long orderId);

    @Override
    OrderAddress address(@Param("orderId") long orderId);

    @Override
    List<OrderReadEvent> events(@Param("orderId") long orderId);

    @Override
    List<OrderAcceptance> acceptances(@Param("orderId") long orderId);

    @Override
    long buyerOrderCount(@Param("userNo") String userNo, @Param("legacyBuyerId") Long legacyBuyerId);
}
