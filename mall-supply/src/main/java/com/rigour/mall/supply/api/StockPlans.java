package com.rigour.mall.supply.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.rigour.mall.foundation.PageResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 备货需求以批准件数为上限，采购渠道、成交价及应付不属于此接口。 */
public interface StockPlans {
    // 每个集合都是对应页面及操作权限的交集。全部权限也展开为有效授权单元，空集合代表无授权。
    record Access(long actorId, String actorName, Set<Long> submit, Set<Long> review,
                  Set<Long> purchase, Set<Long> export, Set<Long> ship,
                  Set<Long> arrival, Set<Long> receive, Set<Long> reviewExport,
                  Set<Long> purchaseLink, Set<Long> arrivalLink) {
        /** 写入和单单导出无需跨页入口，默认关闭额外操作权限。 */
        public Access(long actorId, String actorName, Set<Long> submit, Set<Long> review,
                      Set<Long> purchase, Set<Long> export, Set<Long> ship,
                      Set<Long> arrival, Set<Long> receive) {
            this(actorId, actorName, submit, review, purchase, export, ship, arrival, receive,
                    Set.of(), Set.of(), Set.of());
        }
    }

    record Query(String keyword, String planMonth, Long warehouseId, String status, String progress,
                 String source, String applicant, Boolean pendingOnly, Boolean remainingOnly,
                 LocalDate shippedFrom, LocalDate shippedTo, Instant inspectedFrom, Instant inspectedBefore) {}

    /** 每条结果均可打开详情。两种入口都可见时优先备货计划，否则只可查看到货。 */
    record UrgentPlanLink(String itemKind, long lineId, String planNo, String planId, boolean stockPlan) {}

    record Metrics(long monthCount, long pendingCount, long requestedQty, long awaitingCount,
                   long completedCount, long approvedQty, long qualifiedQty) {}

    record PlanSummary(
            String id, String planNo, String planMonth, String warehouseId, String warehouseName,
            String deliveryAddress, String remark, String applicantId, String applicantName,
            Instant submittedAt, int revision, long version, String status, String progress,
            String productName, int itemCount, long requestedQty, long approvedQty,
            long shippedQty, long qualifiedQty, long rejectedQty, long pendingQty, long remainingQty,
            LocalDate expectedFrom, LocalDate expectedTo, String categoryName, int categoryCount,
            String receivingWarehouseName, String receivingAddress, int warehouseCount,
            String deliveryNo, String carrierName, String trackingNo, Instant inspectedAt,
            String sourceOrderNo, String sourceItemKind, String sourceLineId, Integer sourceShortageQty,
            boolean sourceCancelled, @JsonIgnore boolean ownerScope,
            @JsonIgnore boolean reviewScope, @JsonIgnore boolean independentReviewer,
            @JsonIgnore boolean exportable, @JsonIgnore boolean shippable, @JsonIgnore boolean receivable,
            @JsonIgnore boolean reviewExportable, @JsonIgnore boolean canPurchase,
            @JsonIgnore boolean canTrack) {
        @JsonProperty("actions")
        public List<String> actions() {
            var codes = new ArrayList<String>();
            if (ownerScope && ("DRAFT".equals(status) || "REJECTED".equals(status))) {
                codes.add("stockPlans.submit");
            }
            if (reviewScope && independentReviewer && "PENDING_REVIEW".equals(status)) {
                codes.add("stockPlans.review");
                if (reviewExportable) {
                    codes.add("stockPlans.reviewExport");
                }
            }
            addLineActions(codes, exportable, shippable, receivable, canPurchase, canTrack);
            return codes;
        }
    }

    record Item(
            String id, String skuId, String skuCode, String specSummary, String productCode,
            String productName, String categoryName, String unitMode, int inputQty, int packQty,
            int requestedQty, int approvedQty, long shippedQty, int qualifiedQty, long rejectedQty,
            int pendingQty, int remainingQty, LocalDate expectedOn, String receivingWarehouseId,
            String receivingWarehouseName, String receivingAddress, String imageKey,
            @JsonIgnore boolean exportable, @JsonIgnore boolean shippable, @JsonIgnore boolean receivable,
            @JsonIgnore boolean reviewExportable, @JsonIgnore boolean canPurchase, @JsonIgnore boolean canTrack) {
        @JsonProperty("actions")
        public List<String> actions() {
            var codes = new ArrayList<String>();
            addLineActions(codes, exportable, shippable, receivable, canPurchase, canTrack);
            if (reviewExportable) {
                codes.add("stockPlans.reviewExport");
            }
            return codes;
        }
    }

    private static void addLineActions(List<String> codes, boolean exportable, boolean shippable,
                                       boolean receivable, boolean canPurchase, boolean canTrack) {
        if (canPurchase) {
            codes.add("stockPlans.purchase");
        }
        if (canTrack) {
            codes.add("arrivals");
        }
        if (exportable) {
            codes.add("stockPlans.export");
        }
        if (shippable) {
            codes.add("arrivals.ship");
        }
        if (receivable) {
            codes.add("arrivals.receive");
        }
    }

    record Review(int revision, String reviewerName, String decision, String comment,
                  Instant reviewedAt, String snapshotJson) {}

    record Delivery(String id, String deliveryNo, String carrierName, String trackingNo,
                    LocalDate shippedOn, String status, String remark, Instant createdAt,
                    String createdBy, String createdByName, long version, List<String> photoKeys) {}

    record DeliveryItem(String id, String deliveryId, String planItemId, int shippedQty,
                        int qualifiedQty, int rejectedQty, int pendingQty) {}

    record BatchQuery(String keyword, Long warehouseId, String state) {}

    record ArrivalBatch(String planId, String planNo, String deliveryId, String deliveryNo,
                        String trackingNo, String carrierName, LocalDate shippedOn,
                        String receivingWarehouseId, String receivingWarehouseName,
                        String productName, int itemCount, long shippedQty, long qualifiedQty,
                        long rejectedQty, long pendingQty) {}

    record PurchaseReceipt(String id, String receiptNo, String deliveryId, String inspectorId, String inspectorName,
                           String remark, Instant inspectedAt) {}

    record ReceiptItem(String receiptId, String deliveryItemId, int qualifiedQty, int rejectedQty) {}

    record Detail(PlanSummary plan, List<Item> items, List<Review> reviews, List<Delivery> deliveries,
                  List<DeliveryItem> deliveryItems, List<PurchaseReceipt> receipts, List<ReceiptItem> receiptItems) {}

    // 只接收应用编排层从商品 API 和已授权的业务仓解析得到的快照，不接受客户端价格或库存。
    record Demand(long skuId, String skuCode, String specSummary, String productCode, String productName,
                  String categoryName, String unitMode, int inputQty, int packQty, LocalDate expectedOn,
                  long receivingWarehouseId, String receivingWarehouseName, String receivingAddress, String imageKey) {}

    record Application(boolean submit, String planMonth, long warehouseId, String warehouseName,
                       String deliveryAddress, String remark, List<Demand> items) {}

    record DispatchLine(long planItemId, int shippedQty) {}

    record Dispatch(String requestKey, String carrierName, String trackingNo,
                    @JsonInclude(JsonInclude.Include.NON_NULL) String phoneTail, LocalDate shippedOn,
                    String remark, List<String> photoKeys, List<DispatchLine> items) {}

    record Dispatched(long id, long warehouseId) {}

    record InspectionLine(long deliveryItemId, int qualifiedQty, int rejectedQty) {}

    record Inspection(String requestKey, String remark, List<InspectionLine> items) {}

    /** 按授权收货仓分页，汇总只含可见明细。非法页码或筛选条件拒绝。 */
    PageResponse<PlanSummary> list(Access access, Query query, int page, int size);

    /** 仅按到货查看范围逐批分页。商品匹配不缩减批次内授权行合计，非法筛选或分页参数拒绝。 */
    PageResponse<ArrivalBatch> batches(Access access, BatchQuery query, int page, int size);

    /** 已获订单及全局备货查看权限后，按备货页范围及其到货入口批查本单关联。无可见计划返回空列表。 */
    List<UrgentPlanLink> urgentPlanLinks(Access access, String orderNo);

    /** 列表导出按主键降序分批读取，额外按独立导出仓权限裁剪。空集合表示已读完。 */
    List<PlanSummary> exportBatch(Access access, Set<Long> exportUnits, Query query, Long beforeId);

    /** 统计全部匹配的可见计划及件数，不随分页变化，筛选不合法时拒绝。 */
    Metrics metrics(Access access, Query query);

    /** 返回授权范围内的明细、审批及批次历史。越权与不存在均报未找到。 */
    Detail detail(Access access, long id);

    /** 在可见需求行及有权读取的审批快照中精确匹配图片键，历史图片同时校验新旧仓权限。 */
    boolean hasImage(Access access, String key);

    /** 创建本人草稿或直接提交。调用方须先按提交权限核实每个仓库，重复请求冲突。 */
    long create(Access access, String requestKey, Application application);

    /** 仅申请人可修改草稿或重新提交已驳回计划，提交仓须经授权。旧版本报冲突。 */
    void edit(Access access, long id, long version, Application application);

    /** 仅申请人可删除本人草稿，已提交或版本过期报冲突。 */
    void deleteDraft(Access access, long id, long version);

    /** 按整单审批并保留此次提交快照。需完整仓权限，禁止自审，重复审批报冲突。 */
    long review(Access access, long id, long version, String requestKey, String decision, String comment);

    /** 按批准明细登记同仓同品类发货并增加在途量，超量或重复操作报冲突。 */
    Dispatched dispatch(Access access, long id, long version, Dispatch dispatch);

    /** 按授权批次验收。合格量入库，拒收量释放可补发额度，超收或重复操作报冲突。 */
    long inspect(Access access, long id, long deliveryId, long version, Inspection inspection);
}
