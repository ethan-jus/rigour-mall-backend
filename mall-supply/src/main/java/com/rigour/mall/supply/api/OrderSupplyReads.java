package com.rigour.mall.supply.api;

import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface OrderSupplyReads {
    /** 批量读取订单的未取消履约任务。 */
    List<OrderWarehouseTask> tasks(List<Long> orderIds);

    /** 查询订单的实际发货批次。 */
    List<OrderDeliveryShipment> shipments(long orderId);

    /** 读取该订单配送明细，排除其它订单。 */
    List<OrderDeliveryLine> shipmentLines(long orderId);

    /** 批量查找供应商展示名。 */
    List<OrderSupplierLabel> supplierLabels(List<Long> ids);

    /** 批查出现过仓配任务、发运或仓配异常事实的订单。 */
    List<Long> operationalOrders(List<Long> orderIds);

}
