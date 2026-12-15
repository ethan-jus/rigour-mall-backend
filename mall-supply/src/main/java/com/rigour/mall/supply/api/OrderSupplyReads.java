package com.rigour.mall.supply.api;

import java.util.List;
import java.util.Map;

/**
 * 根据已授权的订单编号读取业务记录，仅未保存编号的历史记录按 ID 匹配。
 * 非空批量参数由订单 ID 映射到订单号，按本次授权的订单 ID 返回结果。
 */
public interface OrderSupplyReads {
    /** 批量读取订单的未取消履约任务。 */
    List<OrderWarehouseTask> tasks(Map<Long, String> orders);

    /** 查询订单的实际发货批次。 */
    List<OrderDeliveryShipment> shipments(long orderId, String orderNo);

    /** 读取该订单配送明细，排除其它订单。 */
    List<OrderDeliveryLine> shipmentLines(long orderId, String orderNo);

    /** 批量按供应商编号查找展示名，主档未保存编号时兼容内部 ID。 */
    List<OrderSupplierLabel> supplierLabels(List<String> supplierCodes, List<Long> legacyIds);

    /** 批查出现过仓配任务、发运或仓配异常事实的订单。 */
    List<Long> operationalOrders(Map<Long, String> orders);

}
