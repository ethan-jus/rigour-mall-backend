package com.rigour.mall.usecase.trade;

import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.trade.api.TradeOrderShipments;
import org.springframework.stereotype.Component;

/** 关联实际客户配送单与履约任务，仓间调拨只改变库存，不计入对客发货。 */
@Component
class OrderShipmentOrigin implements TradeOrderShipments.OriginLookup {
    private final OrderSupplyReads supply;

    OrderShipmentOrigin(OrderSupplyReads supply) {
        this.supply = supply;
    }

    @Override
    public TradeOrderShipments.Origin lock(String orderNo, String shipmentNo) {
        var origin = supply.lockShipmentOrigin(orderNo, shipmentNo);
        return origin == null ? null : new TradeOrderShipments.Origin(origin.taskNo(), origin.warehouseCode());
    }
}
