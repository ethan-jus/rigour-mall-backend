package com.rigour.mall.aftersale.internal;

import com.rigour.mall.aftersale.api.OrderAfterSaleRead;
import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderAfterSaleReadsMapper extends OrderAfterSaleReads {
    @Override
    List<OrderAfterSaleRead> byOrder(@Param("orderId") long orderId);

    @Override
    List<Long> pendingOrders(@Param("orderIds") List<Long> orderIds);
}
