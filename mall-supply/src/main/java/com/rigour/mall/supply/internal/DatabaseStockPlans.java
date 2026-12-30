package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.supply.api.Logistics;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.supply.api.StockPlans;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
class DatabaseStockPlans implements StockPlans {
    private static final Set<String> STATES = Set.of("DRAFT", "PENDING_REVIEW", "REJECTED", "APPROVED", "CLOSED");
    private static final Set<String> PROGRESS = Set.of("WAITING", "SHIPPED", "PARTIAL", "COMPLETED");

    private final StockPlanMapper mapper;
    private final IdGenerator ids;
    private final DatabaseLogistics tracking;
    private final ObjectMapper json;
    private final InventoryService inventory;
    private final WarehouseMapper warehouses;

    DatabaseStockPlans(StockPlanMapper mapper, IdGenerator ids, ObjectMapper json, InventoryService inventory,
                       WarehouseMapper warehouses, DatabaseLogistics tracking) {
        this.tracking = tracking;
        this.mapper = mapper;
        this.ids = ids;
        this.json = json;
        this.inventory = inventory;
        this.warehouses = warehouses;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<PlanSummary> list(Access access, Query query, int page, int size) {
        PageResponse.validate(page, size);
        validate(query);
        long offset = (page - 1L) * size;
        return PageResponse.of(mapper.list(access, query, offset, size), mapper.count(access, query), page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ArrivalBatch> batches(Access access, BatchQuery query, int page, int size) {
        PageResponse.validate(page, size);
        if (query.keyword() != null && query.keyword().length() > 128
                || query.warehouseId() != null && query.warehouseId() < 1
                || invalid(query.state(), Set.of("PENDING", "COMPLETED"))) {
            throw BizException.badRequest("请检查到货批次的筛选条件");
        }
        long offset = (page - 1L) * size;
        return PageResponse.of(mapper.batches(access, query, offset, size),
                mapper.countBatches(access, query), page, size);
    }

    @Override
    public List<UrgentPlanLink> urgentPlanLinks(Access access, String orderNo) {
        return mapper.urgentPlanLinks(access, orderNo);
    }

    @Override
    public List<PlanSummary> exportBatch(Access access, Set<Long> exportUnits, Query query, Long beforeId) {
        validate(query);
        return mapper.exportBatch(access, exportUnits, query, beforeId);
    }

    @Override
    public Metrics metrics(Access access, Query query) {
        validate(query);
        return mapper.metrics(access, query, YearMonth.now(ZoneId.of("Asia/Shanghai")).toString());
    }

    private static void validate(Query query) {
        if (query.keyword() != null && query.keyword().length() > 128
                || query.applicant() != null && query.applicant().length() > 128
                || invalid(query.source(), Set.of("MONTHLY", "URGENT"))
                || query.shippedFrom() != null && query.shippedTo() != null && query.shippedFrom().isAfter(query.shippedTo())
                || query.inspectedFrom() != null && query.inspectedBefore() != null
                    && !query.inspectedFrom().isBefore(query.inspectedBefore())
                || query.warehouseId() != null && query.warehouseId() < 1
                || invalid(query.status(), STATES) || invalid(query.progress(), PROGRESS)
                || query.planMonth() != null && !query.planMonth().isEmpty()
                    && !query.planMonth().matches("[1-9][0-9]{3}-(0[1-9]|1[0-2])")) {
            throw BizException.badRequest("请检查备货计划的筛选条件");
        }
    }

    private static boolean invalid(String value, Set<String> choices) {
        return value != null && !value.isEmpty() && !choices.contains(value);
    }

    @Override
    public boolean hasImage(Access access, String key) {
        return key != null && !key.isBlank() && mapper.hasImage(access, key);
    }

    @Override
    @Transactional(readOnly = true)
    public Detail detail(Access access, long id) {
        PlanSummary plan = requirePlan(access, id);
        List<Item> items = mapper.items(access, id);
        // 采购及仓管只能看到批准的需求，不能由审批历史反查驳回稿或无权限的旧仓。
        List<Review> reviews = plan.ownerScope() || plan.reviewScope() ? mapper.reviews(access, id) : List.of();
        List<DeliveryItem> lines = mapper.deliveryItems(id, items.stream().map(i -> Long.valueOf(i.id())).toList());
        if (lines.isEmpty()) {
            return new Detail(plan, items, reviews, List.of(), List.of(), List.of(), List.of());
        }
        List<Long> batches = lines.stream().map(row -> Long.valueOf(row.deliveryId())).distinct().toList();
        List<Long> lineIds = lines.stream().map(row -> Long.valueOf(row.id())).toList();
        var deliveries = mapper.deliveries(access, batches).stream()
                .map(this::delivery)
                .toList();
        return new Detail(plan, items, reviews, deliveries, lines,
                mapper.receipts(lineIds), mapper.receiptItems(lineIds));
    }

    private Delivery delivery(StockPlanMapper.DeliveryRow row) {
        List<String> keys = row.photoKeysJson() == null
                ? List.of() : List.of(json.readValue(row.photoKeysJson(), String[].class));
        return new Delivery(row.id(), row.deliveryNo(), row.carrierName(), row.trackingNo(),
                row.shippedOn(), row.status(), row.remark(), row.createdAt(), row.createdBy(), row.createdByName(),
                row.version(), keys);
    }

    @Override
    @Transactional
    public long create(Access access, String requestKey, Application application) {
        lockApplication(access, application);
        long id = ids.nextId();
        mapper.insertPlan(id, access, requestKey, application);
        insertItems(id, application);
        return id;
    }

    @Override
    @Transactional
    public void edit(Access access, long id, long version, Application application) {
        PlanSummary plan = owned(access, id, version);
        if (!"DRAFT".equals(plan.status()) && !("REJECTED".equals(plan.status()) && application.submit())) {
            throw BizException.stateConflict("只允许编辑草稿或重新提交驳回单");
        }
        lockApplication(access, application);
        changed(mapper.updatePlan(id, version, access, application));
        if (mapper.deleteItems(id) != plan.itemCount()) {
            throw BizException.stateConflict("计划明细已变更");
        }
        insertItems(id, application);
    }

    private void insertItems(long id, Application form) {
        var skuIds = new HashSet<Long>();
        for (Demand item : form.items()) {
            if (!skuIds.add(item.skuId())) {
                throw BizException.badRequest("同一销售规格只能填写一行");
            }
            StockPlanRules.requireDate(item.expectedOn());
            int qty = StockPlanRules.pieces(item.unitMode(), item.inputQty(), item.packQty());
            mapper.insertItem(ids.nextId(), id, item, qty, 0);
        }
    }

    private void lockApplication(Access access, Application form) {
        // 误建仓删除会在同一仓行上复核引用。多仓统一按 ID 加锁，避免校验之后引用到已删除的仓。
        var destinations = new TreeSet<Long>();
        destinations.add(form.warehouseId());
        for (var item : form.items()) {
            destinations.add(item.receivingWarehouseId());
        }
        for (long warehouseId : destinations) {
            if (warehouses.lockActive(warehouseId, access.submit()) == null) {
                throw BizException.notFound("未找到可用收货仓");
            }
        }
    }

    @Override
    @Transactional
    public void deleteDraft(Access access, long id, long version) {
        if (!"DRAFT".equals(owned(access, id, version).status())) {
            throw BizException.stateConflict("已提交的计划不能删除");
        }
        changed(mapper.deleteDraft(id, version, access.actorId()));
    }

    private PlanSummary owned(Access access, long id, long version) {
        PlanSummary plan = requirePlan(access, id);
        if (!plan.ownerScope()) {
            throw BizException.notFound("未找到可编辑的备货计划");
        }
        ensureVersion(plan, version);
        return plan;
    }

    @Override
    @Transactional
    public long review(Access access, long id, long version, String requestKey, String decision, String comment) {
        PlanSummary plan = requirePlan(access, id);
        if (!plan.reviewScope()) {
            throw BizException.notFound("未找到可审批的备货计划");
        }
        if (!plan.independentReviewer()) {
            throw BizException.forbidden("申请人不能审批自己的备货计划");
        }
        ensureVersion(plan, version);
        if (!"PENDING_REVIEW".equals(plan.status())) {
            throw BizException.stateConflict("只能审批待审批计划");
        }
        if (!"APPROVED".equals(decision) && !"REJECTED".equals(decision)) {
            throw BizException.badRequest("审批决定无效");
        }
        if ("REJECTED".equals(decision) && (comment == null || comment.isBlank())) {
            throw BizException.badRequest("请填写驳回原因");
        }
        // 快照必须来自审批前的提交版本。驳回重提会替换工作明细，历史审批不能回查工作明细。
        String snapshot = json.writeValueAsString(Map.of("plan", plan, "items", mapper.items(access, id)));
        changed(mapper.reviewPlan(id, version, access.actorId(), decision));
        if ("APPROVED".equals(decision) && mapper.approveItems(id) != plan.itemCount()) {
            throw BizException.stateConflict("计划明细已变更");
        }
        long reviewId = ids.nextId();
        mapper.insertReview(reviewId, plan, access, requestKey, decision, comment, snapshot);
        return reviewId;
    }

    @Override
    @Transactional
    public Dispatched dispatch(Access access, long id, long version, Dispatch dispatch) {
        StockPlanRules.requireDate(dispatch.shippedOn());
        var rows = StockPlanRules.shipment(claimApproved(access, id, version), dispatch.items());
        long warehouseId = lockDestination(rows.getFirst().item(), access.ship());
        // 调拨等其他入库也能补占。等到仓锁后再做当前读，避免等待期间缺口缩小却仍按旧余量采购。
        Integer missing = mapper.lockShortage(id);
        if (missing != null && rows.getFirst().qty() > missing - rows.getFirst().item().pendingQty()) {
            throw BizException.stateConflict("订单缺口已变化，请刷新后核对可发数量");
        }
        long deliveryId = ids.nextId();
        String number = "FH" + deliveryId;
        mapper.insertDelivery(deliveryId, id, access, number, dispatch,
                json.writeValueAsString(dispatch.photoKeys()));
        tracking.warehouse(Logistics.Kind.PURCHASE, number, warehouseId, dispatch.carrierName(),
                dispatch.trackingNo(), dispatch.phoneTail());
        for (var row : rows) {
            Item item = row.item();
            long lineId = ids.nextId();
            long skuId = Long.parseLong(item.skuId());
            mapper.insertDeliveryItem(lineId, deliveryId, Long.parseLong(item.id()), skuId, row.qty());
            inventory.purchase(access.actorId(), warehouseId, skuId, number, lineId, 0, row.qty(), item.packQty(), id);
        }
        return new Dispatched(deliveryId, warehouseId);
    }

    @Override
    @Transactional
    public long inspect(Access access, long id, long deliveryId, long version, Inspection inspection) {
        Map<Long, Item> items = claimApproved(access, id, version);
        Map<Long, DeliveryItem> batch = mapper.deliveryItems(id, List.copyOf(items.keySet())).stream()
                .filter(row -> Long.parseLong(row.deliveryId()) == deliveryId)
                .collect(Collectors.toMap(line -> Long.valueOf(line.id()), Function.identity()));
        if (batch.isEmpty()) {
            throw BizException.notFound("未找到发货批次");
        }
        var rows = StockPlanRules.inspection(items, batch, inspection);
        long warehouseId = lockDestination(rows.getFirst().item(), access.receive());
        // 只凭可见行计算余量可能把旧的混仓批次提前结清。整批归属一致后才能按行分次验收。
        if (!mapper.matchesDestination(deliveryId, id, warehouseId)) {
            throw BizException.stateConflict("发货批次与计划明细不一致，请先核对原单");
        }
        long receiptId = ids.nextId();
        String number = "YS" + receiptId;
        mapper.insertReceipt(receiptId, deliveryId, warehouseId, access, number, inspection);
        long pending = batch.values().stream().mapToLong(DeliveryItem::pendingQty).sum();
        for (var row : rows) {
            Item item = row.item();
            InspectionLine line = row.line();
            int total = line.qualifiedQty() + line.rejectedQty();
            pending -= total;
            long lineId = ids.nextId();
            long skuId = Long.parseLong(item.skuId());
            mapper.insertReceiptItem(lineId, receiptId, skuId, line);
            if (line.qualifiedQty() > 0) {
                changed(mapper.receive(id, Long.parseLong(item.id()), line.qualifiedQty()));
            }
            // 拒收也要冲回本批在途数量，只有合格件增加可用库存。任何一步失败均回滚整次验收。
            inventory.purchase(access.actorId(), warehouseId, skuId, number, lineId,
                    line.qualifiedQty(), -total, item.packQty(), id);
        }
        String status = pending == 0 ? "RECEIVED" : "PARTIAL_RECEIVED";
        changed(mapper.updateDelivery(deliveryId, id, access.actorId(), status));
        return receiptId;
    }

    private long lockDestination(Item item, Set<Long> units) {
        // 旧单仍能读取快照，但已停用仓不能继续办理库存业务。锁定到该批次记账完成。
        long warehouseId = Long.parseLong(item.receivingWarehouseId());
        if (warehouses.lockActive(warehouseId, units) == null) {
            throw BizException.notFound("未找到可用收货仓");
        }
        return warehouseId;
    }

    private Map<Long, Item> claimApproved(Access access, long id, long version) {
        PlanSummary plan = requirePlan(access, id);
        ensureVersion(plan, version);
        if (!"APPROVED".equals(plan.status())) {
            throw BizException.stateConflict("只有已批准的计划才可登记发货或验收");
        }
        // 每个批次共用计划头版本。先原子抢占版本，再核对该版本授权行的余量，禁止跨批并发超发。
        changed(mapper.advance(id, version, access.actorId()));
        return mapper.items(access, id).stream()
                .collect(Collectors.toMap(item -> Long.valueOf(item.id()), Function.identity()));
    }

    private PlanSummary requirePlan(Access access, long id) {
        PlanSummary plan = mapper.summary(access, id);
        if (plan == null) {
            throw BizException.notFound("未找到备货计划");
        }
        return plan;
    }

    private static void ensureVersion(PlanSummary plan, long version) {
        if (plan.version() != version) {
            throw BizException.versionConflict("备货计划已更新，请刷新后操作");
        }
    }

    private static void changed(int count) {
        if (count != 1) {
            throw BizException.versionConflict("计划状态或数量已变更，请刷新后操作");
        }
    }
}
