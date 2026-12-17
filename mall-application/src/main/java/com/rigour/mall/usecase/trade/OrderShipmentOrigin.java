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
        if (lines.isEmpty()) throw BizException.stateConflict("配送批次缺少有效实发明细");
        // 仓库可把同一来源拆为多条配送明细。只在本批、同类型、同来源行内累计。
        var quantities = new HashMap<OrderLineKey, Long>();
        for (var line : lines) {
            if (line.shippedQty() <= 0) throw BizException.stateConflict("配送明细实发数量必须为正数");
            var source = OrderLineKey.fromDelivery(line);
            if (source == null) {
                LOG.warn("recordShipment 配送来源异常，订单={} 批次={} 赠品标志={} 实购行={} 赠品行={}",
                        shipment.orderNo(), shipment.shipmentNo(), line.giftFlag(), line.orderItemId(), line.orderGiftId());
                throw BizException.stateConflict("配送明细来源行缺失或与实购、赠品类型不一致");
            }
            quantities.merge(source, (long) line.shippedQty(), Long::sum);
        }
        for (var line : shipment.lines()) {
            var actual = quantities.remove(new OrderLineKey(line.itemKind(), line.lineId()));
            if (actual == null || actual != line.shippedQty()) {
                LOG.warn("recordShipment 配送明细不符，订单={} 批次={} 来源行={}/{} 配送件数={} 回传件数={}",
                        shipment.orderNo(), shipment.shipmentNo(), line.itemKind(), line.lineId(), actual, line.shippedQty());
                throw BizException.stateConflict("本批来源行或实发数量与配送明细不一致");
            }
        }
        if (!quantities.isEmpty()) {
            var missing = quantities.entrySet().iterator().next();
            LOG.warn("recordShipment 配送明细漏报，订单={} 批次={} 未回传行数={} 首个来源行={}/{} 配送件数={}",
                    shipment.orderNo(), shipment.shipmentNo(), quantities.size(),
                    missing.getKey().itemKind(), missing.getKey().lineId(), missing.getValue());
            throw BizException.stateConflict("本批回传未覆盖全部配送明细");
        }
    }
}
