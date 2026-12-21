package com.rigour.mall.supply.api;

import java.util.List;

public interface DispatchedGoods {
    record Line(String orderNo, String shipmentNo, long shipmentItemId, String itemKind, long sourceId,
                String skuCode, int quantity, long warehouseId, long unitId, String warehouseName, boolean active,
                long skuId) {}

    /** 按非空订单集合查实际履约行和发货仓。未能核实来源的配送不返回。 */
    List<Line> lines(List<String> orders);
}
