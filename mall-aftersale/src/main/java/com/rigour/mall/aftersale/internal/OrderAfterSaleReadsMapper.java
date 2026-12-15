package com.rigour.mall.aftersale.internal;

import com.rigour.mall.aftersale.api.OrderAfterSaleRead;
import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderAfterSaleReadsMapper extends OrderAfterSaleReads {
    @Override
    List<OrderAfterSaleRead> byOrder(@Param("orderId") long orderId, @Param("orderNo") String orderNo);

    @Override
    List<Long> pendingOrders(@Param("orders") Map<Long, String> orders);

    @Override
    List<Long> activityOrders(@Param("orders") Map<Long, String> orders);
}
