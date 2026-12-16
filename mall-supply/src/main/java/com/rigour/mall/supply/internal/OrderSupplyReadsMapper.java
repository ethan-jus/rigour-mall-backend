package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.DispatchWarehouse;
import com.rigour.mall.supply.api.OrderDeliveryLine;
import com.rigour.mall.supply.api.OrderDeliveryShipment;
import com.rigour.mall.supply.api.OrderSupplierLabel;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.supply.api.OrderWarehouseTask;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderSupplyReadsMapper extends OrderSupplyReads {
    @Override
    String headquartersCategories(@Param("now") LocalDateTime now, @Param("lock") boolean lock);

    @Override
    List<DispatchWarehouse> dispatchCandidates(@Param("cityCode") String cityCode, @Param("lock") boolean lock);

    @Override
    List<DispatchWarehouse> warehouseLabels(@Param("codes") List<String> codes);

    @Override
    List<OrderWarehouseTask> tasks(@Param("orders") Map<Long, String> orders);

    @Override
    ShipmentOrigin lockShipmentOrigin(@Param("orderNo") String orderNo, @Param("shipmentNo") String shipmentNo);

    @Override
    List<OrderDeliveryLine> lockShipmentLines(@Param("orderNo") String orderNo, @Param("shipmentId") long shipmentId);

    @Override
    List<OrderDeliveryShipment> shipments(@Param("orderNo") String orderNo);

    @Override
    List<OrderDeliveryLine> shipmentLines(@Param("orderNo") String orderNo);

    @Override
    List<OrderSupplierLabel> supplierLabels(@Param("supplierCodes") List<String> supplierCodes);

    @Override
    List<Long> operationalOrders(@Param("orders") Map<Long, String> orders);
}
