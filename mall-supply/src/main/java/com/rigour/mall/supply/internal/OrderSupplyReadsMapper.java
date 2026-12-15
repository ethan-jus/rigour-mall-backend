package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.OrderDeliveryLine;
import com.rigour.mall.supply.api.OrderDeliveryShipment;
import com.rigour.mall.supply.api.OrderSupplierLabel;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.supply.api.OrderWarehouseTask;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderSupplyReadsMapper extends OrderSupplyReads {
    @Override
    List<OrderWarehouseTask> tasks(@Param("orderIds") List<Long> orderIds);

    @Override
    List<OrderDeliveryShipment> shipments(@Param("orderId") long orderId);

    @Override
    List<OrderDeliveryLine> shipmentLines(@Param("orderId") long orderId);

    @Override
    List<OrderSupplierLabel> supplierLabels(@Param("ids") List<Long> ids);
}
