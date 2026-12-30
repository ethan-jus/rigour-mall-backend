package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.FulfillmentCatalog.Product;
import com.rigour.mall.supply.api.OrderFulfillment.Line;
import com.rigour.mall.supply.api.OrderFulfillment.LineProgress;
import com.rigour.mall.supply.api.WarehouseDirectory.Option;
import com.rigour.mall.supply.api.WarehouseFulfillment.Dispatch;
import com.rigour.mall.supply.api.WarehouseFulfillment.ProofTarget;
import com.rigour.mall.supply.api.WarehouseFulfillment.TaskFilter;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;

@Mapper
interface FulfillmentMapper {
    record Request(long id, String hash, String result) {}
    record Destination(long id, String code, long unit) {}
    record Shortage(long id, String taskNo, int missing) {}
    record Target(long id, long warehouse, String taskNo, Long planId) {}
    record Allocation(long id, long lot, int qty) {}
    record LockedTask(long id, String orderNo, long version, String status) {}
    record Header(long id, String taskNo, String orderNo, long version, String status,
                  String shipmentNo, String carrierName, String trackingNo, Instant shippedAt,
                  String shipmentStatus, String receipt) {}
    record Batch(long id, String shipmentNo, Instant shippedAt, String status) {}
    record Delivered(long taskId, String shipmentNo, Long rowId, int shipped) {}
    record Row(long id, long taskId, String itemKind, long lineId, long skuId, String skuCode, String productName,
               int quantity, int reserved, int shipped, String planNo) {}

    void claim(long id, String action, String key, String business, String hash, Long actor);
    Request request(String action, String key);
    int complete(long id, String result);
    boolean existing(String orderNo);
    List<Destination> destinations(List<String> codes);
    void task(long id, String no, String orderNo, long warehouse);
    void line(long id, long task, Line line, Product sku, int reserved, Long plan);
    void urgent(long id, String month, Option warehouse);
    List<LineProgress> progress(String orderNo);
    List<Shortage> waiting(long warehouse, long sku, Long planId);
    int replenish(long id, int qty, Long actor);
    boolean cancelled(String orderNo);
    List<Target> targets(String orderNo);
    int stopPending(long plan);
    Long lockWarehouse(long id);
    Long existingShipment(String orderNo);
    int cancelTasks(String orderNo);
    int clearReservation(long id, int reserved);
    List<Allocation> allocations(long lineId, long warehouse, long sku);

    Long unit(long warehouse, Set<Long> units);
    String orderNo(long warehouse, String taskNo, Set<Long> units);
    long count(long warehouse, TaskFilter filter);
    List<Header> tasks(long warehouse, TaskFilter filter, long offset, int size);
    List<Row> rows(List<Long> tasks, boolean lock);
    LockedTask lockTask(long warehouse, String orderNo, String taskNo);
    ProofTarget proofTarget(long warehouse, String taskNo, String shipmentNo, Set<Long> units);
    Batch lockBatch(long task, String orderNo, long warehouse, String shipmentNo);
    int acknowledge(long shipment, boolean rejected, long actor);
    List<Delivered> delivered(List<Long> tasks, boolean lock);
    int finish(long id, long version, long actor);
    void shipment(long id, String no, LockedTask task, long warehouse, Dispatch form, Instant time, long actor);
    void shipmentItem(long id, long shipment, Row row, long actor);
    void gift(long id, long shipment, String orderNo, Row row, Instant time, long actor);
    int shipped(long id, int qty, long actor);
}
