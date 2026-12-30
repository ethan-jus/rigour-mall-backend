package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.StockPlans;
import com.rigour.mall.supply.api.StockPlans.Access;
import com.rigour.mall.supply.api.StockPlans.Application;
import com.rigour.mall.supply.api.StockPlans.Demand;
import com.rigour.mall.supply.api.StockPlans.Dispatch;
import com.rigour.mall.supply.api.StockPlans.Query;
import com.rigour.mall.supply.api.StockPlans.PlanSummary;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;

@Mapper
interface StockPlanMapper {
    record DeliveryRow(String id, String deliveryNo, String carrierName, String trackingNo,
                       LocalDate shippedOn, String status, String remark, Instant createdAt,
                       String createdBy, String createdByName, long version, String photoKeysJson) {}

    long count(Access scope, Query query);

    StockPlans.Metrics metrics(Access scope, Query query, String month);

    List<PlanSummary> list(Access scope, Query query, long offset, int size);

    long countBatches(Access scope, StockPlans.BatchQuery query);

    List<StockPlans.ArrivalBatch> batches(Access scope, StockPlans.BatchQuery query, long offset, int size);

    List<StockPlans.UrgentPlanLink> urgentPlanLinks(Access scope, String orderNo);

    List<PlanSummary> exportBatch(Access scope, Set<Long> exportUnits, Query query, Long beforeId);

    PlanSummary summary(Access scope, long id);

    List<StockPlans.Item> items(Access scope, long id);

    boolean hasImage(Access scope, String key);

    List<StockPlans.Review> reviews(Access scope, long id);

    List<StockPlans.DeliveryItem> deliveryItems(long id, List<Long> itemIds);

    boolean matchesDestination(long deliveryId, long planId, long warehouseId);

    List<DeliveryRow> deliveries(Access scope, List<Long> deliveryIds);

    List<StockPlans.PurchaseReceipt> receipts(List<Long> deliveryItemIds);

    List<StockPlans.ReceiptItem> receiptItems(List<Long> deliveryItemIds);

    int insertPlan(long id, Access scope, String requestKey, Application form);

    int updatePlan(long id, long version, Access scope, Application form);

    int deleteDraft(long id, long version, long actorId);

    int deleteItems(long id);

    int insertItem(long id, long planId, Demand item, int qty, int approvedQty);

    int reviewPlan(long id, long version, long actorId, String decision);

    int approveItems(long id);

    int insertReview(long id, PlanSummary plan, Access scope, String requestKey, String decision,
                     String comment, String snapshotJson);

    Integer lockShortage(long planId);

    int advance(long id, long version, long actorId);

    int insertDelivery(long id, long planId, Access scope, String deliveryNo,
                       Dispatch form, String photoKeysJson);

    int insertDeliveryItem(long id, long deliveryId, long planItemId, long skuId, int qty);

    int updateDelivery(long id, long planId, long actorId, String status);

    int insertReceipt(long id, long deliveryId, long warehouseId, Access scope,
                      String receiptNo, StockPlans.Inspection form);

    int insertReceiptItem(long id, long receiptId, long skuId, StockPlans.InspectionLine item);

    int receive(long planId, long itemId, int qty);
}
