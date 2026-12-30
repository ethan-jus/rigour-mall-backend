package com.rigour.mall.supply.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.rigour.mall.foundation.PageResponse;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/** 仓管按授权业务仓办理客户出库。调拨、采购登记与客户配送各用独立单据。 */
public interface WarehouseFulfillment {
    record Access(Set<Long> view, Set<Long> ship, Set<Long> accept, boolean shipmentConnected,
                  boolean acceptanceConnected) {}

    record TaskFilter(String keyword, String taskNo, String shipmentNo, String stage) {}

    enum TradeReceiptStatus { ACCEPTED, EXCEPTION }

    record FulfillmentTask(String taskNo, String orderNo, long version, String stage, boolean canShip,
                           String blockedReason, List<FulfillmentTaskLine> lines, String shipmentNo,
                           String carrierName, String trackingNo, Instant shippedAt, boolean canAccept,
                           String acceptanceBlockedReason, String acceptanceNo, Instant acceptedAt,
                           List<String> proofKeys, TradeReceiptStatus tradeReceiptStatus) {
        /** 交易只提供批次签收事实，不推断逐行件数或生成员工凭证。 */
        public FulfillmentTask withTradeReceipt(TradeReceiptStatus status) {
            String reason = status == TradeReceiptStatus.ACCEPTED ? "交易侧已签收，无需重复登记"
                    : "交易侧已登记，请核对拒收、短收或缺失的签收明细，无需重复登记";
            return new FulfillmentTask(taskNo, orderNo, version, stage, canShip, blockedReason, lines,
                    shipmentNo, carrierName, trackingNo, shippedAt, false, reason, null, null, List.of(), status);
        }
    }

    record FulfillmentTaskLine(String itemKind, String lineId, String skuCode, String productName, int quantity,
                               int reservedQty, int shortageQty, int shippedQty, String urgentPlanNo,
                               Integer acceptedQty, Integer rejectedQty, Integer batchShippedQty) {}

    record Dispatch(String requestKey, long version, String carrierName, String trackingNo,
                    @JsonInclude(JsonInclude.Include.NON_NULL) String phoneTail) {}

    record Shipped(String itemKind, long lineId, int shippedQty) {}

    record Shipment(String shipmentNo, Instant shippedAt, List<Shipped> lines) {}

    record DispatchResult(Shipment shipment, boolean replay) {}

    record Counted(String itemKind, long lineId, int acceptedQty, int rejectedQty) {}

    record AcceptanceForm(String requestKey, long version, String shipmentNo, Instant acceptedAt,
                          List<String> proofKeys, List<Counted> lines) {}

    record Receipt(String acceptanceNo, String shipmentNo, Instant acceptedAt, List<String> proofKeys,
                   List<Counted> lines) {}

    record ReceiptResult(Receipt receipt, boolean replay) {}

    record ProofTarget(long shipmentId, boolean registered) {}

    /** 本仓可见任务。出库和签收分别核对操作权限及交易接入，签收凭证仅返回本仓获授权人员。 */
    PageResponse<FulfillmentTask> tasks(Access access, long warehouseId, TaskFilter filter, int page, int size);

    /** 先检查操作范围，再返回任务所属订单号供交易锁单。越权和缺失均返回未找到。 */
    String orderNo(Set<Long> units, long warehouseId, String taskNo);

    /** 必须在锁单后的同一事务内调用，并将首次结果写入交易。同键重放不重复扣账，缺货或串单拒绝。 */
    DispatchResult ship(Set<Long> units, long actor, long warehouseId, String orderNo, String taskNo, Dispatch form);

    /** 已授权任务的签收凭证归属。用于事务外私桶写入，锁单后仍复核归属及重放。 */
    ProofTarget proofTarget(Set<Long> units, long warehouseId, String taskNo, String shipmentNo);

    /** 锁单后采集本批全部实发商品及赠品的员工签收依据。首次结果须同事务写入交易，失败整体回滚。 */
    ReceiptResult collect(Set<Long> units, long actor, long warehouseId, String orderNo, String taskNo,
                          AcceptanceForm form);
}
