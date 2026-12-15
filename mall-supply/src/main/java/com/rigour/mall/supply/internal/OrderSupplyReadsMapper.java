package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.OrderDeliveryLine;
import com.rigour.mall.supply.api.OrderDeliveryShipment;
import com.rigour.mall.supply.api.OrderSupplierLabel;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.supply.api.OrderWarehouseTask;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderSupplyReadsMapper extends OrderSupplyReads {
    @Override
    List<OrderWarehouseTask> tasks(@Param("orders") Map<Long, String> orders);

    @Override
    List<OrderDeliveryShipment> shipments(@Param("orderId") long orderId, @Param("orderNo") String orderNo);

    @Override
    List<OrderDeliveryLine> shipmentLines(@Param("orderId") long orderId, @Param("orderNo") String orderNo);

    @Override
    List<OrderSupplierLabel> supplierLabels(@Param("supplierCodes") List<String> supplierCodes,
                                              @Param("legacyIds") List<Long> legacyIds);

    @Override
    List<Long> operationalOrders(@Param("orders") Map<Long, String> orders);
}
