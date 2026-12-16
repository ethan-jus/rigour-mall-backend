package com.rigour.mall.trade.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.trade.api.AdminOrderRequestFact;
import com.rigour.mall.trade.api.TradeOrderShipments.Shipment;
import com.rigour.mall.trade.api.TradeOrderShipments.ShippedLine;
import com.rigour.mall.trade.internal.model.ShipmentStatusEvent;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 同一出库事务内登记客户配送批次、累加订单行及写入订单状态日志。 */
@Mapper
interface TradeOrderShipmentMapper extends BaseMapper<ShipmentStatusEvent> {
    String lockStatus(@Param("orderNo") String orderNo);

    void reserve(@Param("id") long id, @Param("shipment") Shipment shipment, @Param("hash") String hash);

    AdminOrderRequestFact reservation(@Param("shipmentNo") String shipmentNo);

    int shipItems(@Param("shipment") Shipment shipment, @Param("lines") List<ShippedLine> lines);

    int shipGifts(@Param("shipment") Shipment shipment, @Param("lines") List<ShippedLine> lines);

    int advance(@Param("shipment") Shipment shipment, @Param("previous") String previous);

    int complete(@Param("shipment") Shipment shipment, @Param("utc") LocalDateTime utc);

    /** 签收前按订单与批次精确锁定已登记的出库时间，UTC。未登记返回空。 */
    LocalDateTime recordedAt(@Param("orderNo") String orderNo, @Param("shipmentNo") String shipmentNo);

    /** 签收前读取该批全部实购与赠品来源行及实发数量，不使用当前累计发货量。 */
    List<ShippedLine> recordedLines(@Param("orderNo") String orderNo, @Param("shipmentNo") String shipmentNo);
}
