package com.rigour.mall;

import com.rigour.mall.trade.api.TradeOrderShipments.Shipment;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;

/** 测试仓储实际配送凭据。每批写真实任务与配送单，不替代订单侧校验和数量更新。 */
public final class OrderShipmentFixture {
    private static final AtomicLong IDS = new AtomicLong(850000);

    private OrderShipmentFixture() {}

    /** 返回测试任务及配送单使用的主键，用于验证归属变更。 */
    public static long save(JdbcTemplate jdbc, Shipment shipment, String warehouseCode) {
        long id = IDS.incrementAndGet();
        jdbc.update("""
                INSERT INTO supply_warehouse(id,warehouse_code,name,iam_unit_id)
                VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE id=id
                """, id, warehouseCode, warehouseCode, id);
        long warehouse = jdbc.queryForObject("SELECT id FROM supply_warehouse WHERE warehouse_code=?",
                Long.class, warehouseCode);
        jdbc.update("""
                INSERT INTO supply_fulfillment_task(id,task_no,order_no,warehouse_id,status)
                VALUES (?,?,?,?,'SHIPPED')
                """, id, "TASK-" + id, shipment.orderNo(), warehouse);
        jdbc.update("""
                INSERT INTO supply_shipment(id,shipment_no,task_id,order_no,warehouse_id,shipped_at)
                VALUES (?,?,?,?,?,?)
                """, id, shipment.shipmentNo(), id, shipment.orderNo(), warehouse,
                LocalDateTime.ofInstant(shipment.shippedAt().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC));
        return id;
    }
}
