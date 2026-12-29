package com.rigour.mall.supply.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** 库存以件过账。所有入口使用服务端解析的 IAM 授权单元集合。 */
public interface Inventory {
    record Operator(long actor, Set<Long> units, String requestKey) {}
    record Balance(String skuId, int availableQty, int reservedQty, int inTransitQty,
                   int safetyStockQty, long version) {}
    record Lot(String id, String skuId, String sourceType, String sourceNo, Instant receivedAt,
               String inputUnit, int inputQty, int packQty, int originalQty, int remainingQty,
               long version, String sourceItemId) {}
    record Entry(String skuId, String lotId, String bizType, String bizNo, int deltaAvailable,
                 int deltaReserved, int deltaInTransit, int afterAvailable, Integer afterReserved,
                 Integer afterInTransit, Instant occurredAt, String reason, @JsonIgnore Long operatorId,
                 String sourcePlanNo, @JsonIgnore long ledgerId) {}
    record LedgerFilter(Long skuId, Long lotId, String bizType, boolean transitOnly, Instant from, Instant before) {}
    record Input(long skuId, String inputUnit, int inputQty, int packQty) {}
    record Dispatch(long lotId, long version, int qty) {}
    record Inspection(@JsonIgnore Long receiptId, String itemId, int qualifiedQty, int damagedQty,
                      int rejectedQty, int shortQty, String reason) {}
    record TransferHeader(String id, String transferNo, String fromWarehouseId, String fromName,
                          String toWarehouseId, String toName, String address, String carrierName,
                          String trackingNo, Instant dispatchedAt, String status, long version,
                          @JsonIgnore String photosJson) {}
    record Line(@JsonIgnore long orderId, String id, String lotId, String skuId, int shippedQty,
                Integer packQty, int qualifiedQty, int damagedQty, int rejectedQty, int shortQty) {
        public int pending() {
            return shippedQty - qualifiedQty - damagedQty - rejectedQty - shortQty;
        }
    }
    record Receipt(String receiptNo, Instant receivedAt, List<String> photoKeys, List<Inspection> items) {}
    record Transfer(@JsonUnwrapped TransferHeader header, List<String> photoKeys,
                    List<Line> items, List<Receipt> receipts) {}
    record ChecklistRow(String transferNo, String fromName, String toName, String address,
                        String carrierName, String trackingNo, String lotId, String skuId,
                        int shippedQty, Integer packQty, int qualifiedQty, int damagedQty,
                        int rejectedQty, int shortQty, int pending) {}
    record Fulfillment(String orderNo, String shipmentNo, String status, String no, String skuId, Integer qty,
                       String trackingNo, Instant occurredAt, String lineId, String itemKind, String skuCode,
                       String productName, Integer quantity, Integer reservedQty, Integer shippedQty,
                       String taskStatus, String carrierName, Instant shippedAt) {}
    record Source(String sourceNo, String sourceType, String planNo, String deliveryNo, String receiptNo,
                  String transferNo, String sourceLotId, String fromName, String toName, String address,
                  String carrierName, String trackingNo, Instant dispatchedAt, LocalDate shippedOn, Instant receivedAt,
                  @JsonIgnore Long operatorId, String reason, @JsonIgnore String photoJson) {}

    /** 只查本仓已入库批次的来源，越权、停用或批次不存在均返回 404。 */
    Source source(Set<Long> units, long warehouseId, long lotId);

    /** 根据已授权仓库返回只读履约任务与发货行。 */
    List<Fulfillment> fulfillment(Set<Long> units, long warehouseId);

    /** 本仓仍待验收的采购发货行，已核数量含合格与拒收。 */
    record PurchaseTransit(String skuId, String planNo, String deliveryNo, String carrierName, String trackingNo,
                           LocalDate shippedOn, int shippedQty, int inspectedQty) {}
    record Snapshot(List<Balance> balances, List<Lot> lots, List<Entry> ledger, List<Transfer> transfers,
                    List<PurchaseTransit> purchaseTransit) {}
    record Shipment(long targetWarehouseId, String carrierName, String trackingNo,
                    @JsonInclude(JsonInclude.Include.NON_NULL) String phoneTail,
                    List<String> photoKeys, List<Dispatch> items) {}

    /** 仅返回已授权且启用仓库的余额、批次、流水和相关调拨，越权返回 404。 */
    Snapshot snapshot(Set<Long> units, long warehouseId);

    /** 只查授权启用仓的余额，不加载库存历史。 */
    List<Balance> balances(Set<Long> units, long warehouseId);

    /** 导出逐批校验仓库权限。按发生时间和记录 ID 倒序，以上一批末行为游标。 */
    List<Entry> ledgerBatch(Set<Long> units, long warehouseId, LedgerFilter filter, Entry cursor, int limit);

    /** 指定单据须关联授权启用仓，否则返回 404。未指定时仅查本仓待收行。 */
    List<ChecklistRow> checklist(Set<Long> units, long warehouseId, Long transferId);

    /** 按真实 SKU 箱规整批入账，重复请求冲突。 */
    String receive(Operator op, long warehouseId, List<Input> items, String reason);

    /** 按批次版本更正，不改变原始记录，余额不足或过期时整笔失败。 */
    String adjust(Operator op, long warehouseId, long lotId, long version, int delta, String reason);

    /** 双仓均需授权，同单行共用物流，原子扣源仓并加目标仓在途。 */
    String dispatch(Operator op, long fromId, Shipment shipment);

    /** 调拨签收和最终短少各按对应权限校验目标仓，不能超额冲减在途。 */
    String inspect(Operator op, long orderId, long version, List<Inspection> items, List<String> photoKeys);
}
