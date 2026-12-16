package com.rigour.mall.usecase.trade;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.trade.api.TradeOrderShipments;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 关联实际客户配送单与履约任务，仓间调拨只改变库存，不计入对客发货。 */
@Component
class OrderShipmentOrigin implements TradeOrderShipments.OriginLookup {
    private static final Logger LOG = LoggerFactory.getLogger(OrderShipmentOrigin.class);
    private final OrderSupplyReads supply;

    OrderShipmentOrigin(OrderSupplyReads supply) {
        this.supply = supply;
    }

    @Override
    public TradeOrderShipments.Origin lock(TradeOrderShipments.Shipment shipment, boolean replay) {
        var origin = supply.lockShipmentOrigin(shipment.orderNo(), shipment.shipmentNo());
        if (origin == null) return null;
        if (!replay) verifyDelivery(shipment, origin);
        return new TradeOrderShipments.Origin(origin.taskNo(), origin.warehouseCode());
    }

    private void verifyDelivery(TradeOrderShipments.Shipment shipment, OrderSupplyReads.ShipmentOrigin batch) {
        if (!LocalDateTime.ofInstant(shipment.shippedAt(), ZoneOffset.UTC).equals(batch.shippedAt())) {
            throw BizException.stateConflict("实发时间与配送批次不一致");
        }
        var lines = supply.lockShipmentLines(shipment.orderNo(), batch.shipmentId());
        if (lines.isEmpty()) {
            LOG.info("recordShipment 配送单尚无明细，按本批回传的订单来源行核对，订单={} 批次={}",
                    shipment.orderNo(), shipment.shipmentNo());
            return;
        }
        // 同一实购行可分多条配送明细。赠品的 order_item_id 可空，不能当作订单赠品行 ID。
        var sales = new HashMap<Long, Long>();
        long gifts = 0;
        for (var line : lines) {
            if (line.shippedQty() <= 0) throw BizException.stateConflict("配送明细实发数量必须为正数");
            if (line.gift()) {
                gifts += line.shippedQty();
            } else if (line.orderItemId() == null || line.orderItemId() <= 0) {
                throw BizException.stateConflict("配送明细缺少实购来源行");
            } else {
                sales.merge(line.orderItemId(), (long) line.shippedQty(), Long::sum);
            }
        }
        for (var line : shipment.lines()) {
            if ("GIFT".equals(line.itemKind())) {
                gifts -= line.shippedQty();
            } else if (!sales.remove(line.lineId(), (long) line.shippedQty())) {
                throw BizException.stateConflict("本批实购来源行或实发数量与配送明细不一致");
            }
        }
        if (!sales.isEmpty() || gifts != 0) throw BizException.stateConflict("本批实购明细或赠品总数与配送明细不一致");
    }
}
