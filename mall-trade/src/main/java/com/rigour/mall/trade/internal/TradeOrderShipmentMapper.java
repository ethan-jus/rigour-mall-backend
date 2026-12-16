package com.rigour.mall.trade.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.trade.api.TradeOrderShipments.Origin;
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

    /** 订单加锁后查询尚未接单的推送记录。无记录的历史订单、已接单的订单返回空。 */
    Long pendingFulfillmentId(@Param("orderNo") String orderNo);

    void reserve(@Param("id") long id, @Param("shipment") Shipment shipment, @Param("hash") String hash);

    Reservation reservation(@Param("shipmentNo") String shipmentNo);

    /**
     * @param requestHash 原始调用字段规范化摘要，兼容未保存任务和仓库的历史批次
     * @param completed 是否已写入回执
     * @param taskNo 首次实发履约任务编号
     * @param warehouseCode 首次实际出库仓编码
     */
    record Reservation(String requestHash, boolean completed, String taskNo, String warehouseCode) {}

    int shipItems(@Param("shipment") Shipment shipment, @Param("lines") List<ShippedLine> lines);

    int shipGifts(@Param("shipment") Shipment shipment, @Param("lines") List<ShippedLine> lines);

    int advance(@Param("shipment") Shipment shipment, @Param("previous") String previous);

    int complete(@Param("shipment") Shipment shipment, @Param("utc") LocalDateTime utc, @Param("origin") Origin origin);

    /** 签收前按订单与批次精确锁定已登记的出库时间，UTC。未登记返回空。 */
    LocalDateTime recordedAt(@Param("orderNo") String orderNo, @Param("shipmentNo") String shipmentNo);

    /** 签收前读取该批全部实购与赠品来源行及实发数量，不使用当前累计发货量。 */
    List<ShippedLine> recordedLines(@Param("orderNo") String orderNo, @Param("shipmentNo") String shipmentNo);
}
