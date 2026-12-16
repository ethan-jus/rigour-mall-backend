package com.rigour.mall.supply.api;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 根据已授权的订单编号读取业务记录。
 * 非空批量参数由订单 ID 映射到订单号，按本次授权的订单 ID 返回结果。
 */
public interface OrderSupplyReads {
    /** 查询当前生效的总部直发品类编码数组，提交时锁定策略。 */
    String headquartersCategories(LocalDateTime now, boolean lock);

    /** 按收货城市查询可用城市仓及总部仓，提交时锁定仓库。 */
    List<DispatchWarehouse> dispatchCandidates(String cityCode, boolean lock);

    /** 按非空仓库编码集合批量回显历史订单仓名，保留已停用仓。 */
    List<DispatchWarehouse> warehouseLabels(List<String> codes);

    /** 批量读取订单的未取消履约任务。 */
    List<OrderWarehouseTask> tasks(Map<Long, String> orders);

    /** 查询订单的实际发货批次。 */
    List<OrderDeliveryShipment> shipments(String orderNo);

    /** 读取该订单配送明细，排除其它订单。 */
    List<OrderDeliveryLine> shipmentLines(String orderNo);

    /** 批量按供应商编号查找展示名。 */
    List<OrderSupplierLabel> supplierLabels(List<String> supplierCodes);

    /** 批查出现过仓配任务、发运或仓配异常事实的订单。 */
    List<Long> operationalOrders(Map<Long, String> orders);

}
