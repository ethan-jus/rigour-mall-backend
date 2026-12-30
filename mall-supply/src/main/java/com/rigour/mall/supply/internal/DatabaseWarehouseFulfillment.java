package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.supply.api.EvidenceStore;
import com.rigour.mall.supply.api.WarehouseFulfillment;
import com.rigour.mall.supply.internal.FulfillmentMapper.Delivered;
import com.rigour.mall.supply.internal.FulfillmentMapper.Header;
import com.rigour.mall.supply.internal.FulfillmentMapper.LockedTask;
import com.rigour.mall.supply.internal.FulfillmentMapper.Row;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseWarehouseFulfillment implements WarehouseFulfillment {
    private final FulfillmentMapper db;
    private final WarehouseMapper warehouses;
    private final InventoryService inventory;
    private final FulfillmentRequests requests;
    private final IdGenerator ids;
    private final EvidenceStore evidence;

    DatabaseWarehouseFulfillment(FulfillmentMapper db, WarehouseMapper warehouses, InventoryService inventory,
                                 FulfillmentRequests requests, IdGenerator ids, EvidenceStore evidence) {
        this.db = db;
        this.warehouses = warehouses;
        this.inventory = inventory;
        this.requests = requests;
        this.ids = ids;
        this.evidence = evidence;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<FulfillmentTask> tasks(Access access, long warehouseId, TaskFilter filter, int page, int size) {
        PageResponse.validate(page, size);
        Long unit = db.unit(warehouseId, access.view());
        if (unit == null) {
            throw BizException.notFound("仓库不可用或不在授权范围内");
        }
        var headers = db.tasks(warehouseId, filter, (page - 1L) * size, size);
        long total = db.count(warehouseId, filter);
        if (headers.isEmpty()) {
            return PageResponse.of(List.of(), total, page, size);
        }
        var rows = db.rows(headers.stream().map(Header::id).distinct().toList(), false).stream()
                .collect(Collectors.groupingBy(Row::taskId));
        var shipped = headers.stream().filter(h -> "SHIPPED".equals(h.status())).map(Header::id).distinct().toList();
        var batches = new HashMap<String, Map<Long, Integer>>();
        if (!shipped.isEmpty()) {
            var items = db.delivered(shipped, false).stream().collect(Collectors.groupingBy(Delivered::taskId));
            for (long id : shipped) {
                batches.putAll(quantities(rows.get(id), items.getOrDefault(id, List.of())));
            }
        }
        var items = headers.stream()
                .map(h -> task(h, rows.get(h.id()), batches.get(h.shipmentNo()), access, unit))
                .toList();
        return PageResponse.of(items, total, page, size);
    }

    private record Source(String itemKind, long lineId) {}

    // 按履约行主键合并同一来源的拆行。整任务累计不符时不提供任何批次的可签数量。
    private static Map<String, Map<Long, Integer>> quantities(List<Row> rows, List<Delivered> items) {
        var remaining = new HashMap<Long, Integer>();
        for (var row : rows) {
            remaining.put(row.id(), row.shipped());
        }
        var batches = new HashMap<String, Map<Long, Integer>>();
        for (var item : items) {
            Integer available = remaining.get(item.rowId());
            if (available == null || item.shipped() <= 0 || item.shipped() > available) {
                return Map.of();
            }
            remaining.put(item.rowId(), available - item.shipped());
            batches.computeIfAbsent(item.shipmentNo(), ignored -> new HashMap<>())
                    .merge(item.rowId(), item.shipped(), Integer::sum);
        }
        if (remaining.values().stream().anyMatch(qty -> qty != 0)) {
            return Map.of();
        }
        return batches;
    }

    private FulfillmentTask task(Header h, List<Row> rows, Map<Long, Integer> batch, Access access, long unit) {
        Receipt receipt = h.receipt() == null ? null : requests.snapshot(h.receipt(), Receipt.class);
        Map<Source, Counted> counts = receipt == null ? Map.of() : indexed(receipt.lines());
        var lines = rows.stream().map(row -> {
            var count = counts.get(new Source(row.itemKind(), row.lineId()));
            return new FulfillmentTaskLine(row.itemKind(), Long.toString(row.lineId()), row.skuCode(),
                    row.productName(), row.quantity(), row.reserved(), row.quantity() - row.reserved() - row.shipped(),
                    row.shipped(), row.planNo(), count == null ? null : count.acceptedQty(),
                    count == null ? null : count.rejectedQty(), batch == null ? null : batch.getOrDefault(row.id(), 0));
        }).toList();
        boolean shipped = "SHIPPED".equals(h.status());
        boolean waiting = lines.stream().anyMatch(l -> l.shortageQty() > 0);
        String stage = shipped ? "SHIPPED" : waiting ? "WAITING_STOCK" : "READY_TO_SHIP";
        String reason = null;
        if (!shipped) {
            if (!access.ship().contains(unit)) {
                reason = "无本仓出库权限";
            } else if (waiting) {
                reason = "需等本仓商品和赠品备齐";
            } else if (!access.shipmentConnected()) {
                reason = "交易实发接口尚未接入";
            }
        }
        boolean permitted = access.accept().contains(unit);
        String blocked = null;
        if (shipped && receipt == null) {
            if (!permitted) {
                blocked = "无本仓客户签收权限";
            } else if (!canCollect(h.shipmentStatus())) {
                blocked = "当前配送批次不可登记签收";
            } else if (batch == null) {
                blocked = "配送明细与履约记录不符，请核对实发批次";
            } else if (!access.acceptanceConnected()) {
                blocked = "交易签收接口尚未接入";
            }
        }
        return new FulfillmentTask(h.taskNo(), h.orderNo(), h.version(), stage, !shipped && reason == null,
                reason, lines, h.shipmentNo(), h.carrierName(), h.trackingNo(), h.shippedAt(),
                shipped && receipt == null && blocked == null, blocked, receipt == null ? null : receipt.acceptanceNo(),
                receipt == null ? null : receipt.acceptedAt(), receipt != null && permitted ? receipt.proofKeys() : List.of(),
                null);
    }

    @Override
    public String orderNo(Set<Long> units, long warehouseId, String taskNo) {
        String orderNo = db.orderNo(warehouseId, taskNo, units);
        if (orderNo == null) {
            throw BizException.notFound("本仓没有此出库任务");
        }
        return orderNo;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public DispatchResult ship(Set<Long> units, long actor, long warehouseId, String orderNo, String taskNo,
                               Dispatch form) {
        var task = lockTask(units, warehouseId, orderNo, taskNo);
        // 先确认任务归属，重放时不再要求未发货或旧版本仍有效。
        var result = requests.run("SHIP", form.requestKey(), taskNo, actor,
                List.of(actor, warehouseId, orderNo, taskNo, form), Shipment.class,
                () -> dispatch(actor, warehouseId, task, form));
        return new DispatchResult(result.data(), result.replay());
    }

    private LockedTask lockTask(Set<Long> units, long warehouseId, String orderNo, String taskNo) {
        if (warehouses.lockActive(warehouseId, units) == null) {
            throw BizException.notFound("仓库不可用或不在授权范围内");
        }
        var task = db.lockTask(warehouseId, orderNo, taskNo);
        if (task == null) {
            throw BizException.stateConflict("出库任务与订单不匹配");
        }
        return task;
    }

    private Shipment dispatch(long actor, long warehouse, LockedTask task, Dispatch form) {
        if (task.version() != form.version()) {
            throw BizException.versionConflict("任务已更新，请刷新后再试");
        }
        // 各仓可先后发货，同一任务的实购与赠品必须全部占齐，不能由客户端选择部分行。
        var rows = db.rows(List.of(task.id()), true);
        if (!"PENDING".equals(task.status()) || rows.stream().anyMatch(row -> row.reserved() != row.quantity())) {
            throw BizException.stateConflict("请确认任务待出库且本仓商品与赠品已备齐");
        }
        if (rows.isEmpty() || db.finish(task.id(), form.version(), actor) != 1) {
            throw BizException.stateConflict("本仓任务无法出库");
        }
        long id = ids.nextId();
        String no = "PS" + id;
        Instant time = Instant.now().truncatedTo(ChronoUnit.MICROS);
        db.shipment(id, no, task, warehouse, form, time, actor);
        var lines = new ArrayList<Shipped>();
        for (Row row : rows) {
            if (db.shipped(row.id(), row.reserved(), actor) != 1) {
                throw BizException.stateConflict("实发件数与订单预占不一致");
            }
            inventory.deduct(actor, warehouse, row, no);
            db.shipmentItem(ids.nextId(), id, row, actor);
            if ("GIFT".equals(row.itemKind())) {
                db.gift(ids.nextId(), id, task.orderNo(), row, time, actor);
            }
            lines.add(new Shipped(row.itemKind(), row.lineId(), row.reserved()));
        }
        return new Shipment(no, time, List.copyOf(lines));
    }

    @Override
    public ProofTarget proofTarget(Set<Long> units, long warehouseId, String taskNo, String shipmentNo) {
        var target = db.proofTarget(warehouseId, taskNo, shipmentNo, units);
        if (target == null) {
            throw BizException.stateConflict("配送批次与本仓任务不匹配");
        }
        return target;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ReceiptResult collect(Set<Long> units, long actor, long warehouseId, String orderNo, String taskNo,
                                 AcceptanceForm form) {
        var task = lockTask(units, warehouseId, orderNo, taskNo);
        var batch = db.lockBatch(task.id(), orderNo, warehouseId, form.shipmentNo());
        if (batch == null || !batch.shipmentNo().equals(form.shipmentNo())) {
            throw BizException.stateConflict("配送批次与本仓任务不匹配");
        }
        var lines = form.lines().stream().sorted(Comparator.comparing(Counted::itemKind)
                .thenComparingLong(Counted::lineId)).toList();
        var normalized = new AcceptanceForm(form.requestKey(), form.version(), form.shipmentNo(),
                form.acceptedAt().truncatedTo(ChronoUnit.MICROS), form.proofKeys(), lines);
        var result = requests.run("ACCEPT", form.requestKey(), batch.shipmentNo(), actor,
                List.of(actor, warehouseId, orderNo, taskNo, normalized), Receipt.class,
                () -> confirm(actor, warehouseId, task, batch, normalized));
        return new ReceiptResult(result.data(), result.replay());
    }

    private static boolean canCollect(String status) {
        return "SHIPPED".equals(status) || "DELIVERED".equals(status);
    }

    private Receipt confirm(long actor, long warehouse, LockedTask task, FulfillmentMapper.Batch batch,
                            AcceptanceForm form) {
        if (task.version() != form.version()) {
            throw BizException.versionConflict("任务已更新，请刷新后再试");
        }
        if (!"SHIPPED".equals(task.status()) || !canCollect(batch.status())) {
            throw BizException.stateConflict("当前配送批次不可登记签收");
        }
        if (form.acceptedAt().isBefore(batch.shippedAt()) || form.acceptedAt().isAfter(Instant.now())) {
            throw BizException.badRequest("实际签收时间须在出库时间与当前时间之间");
        }
        var counts = indexed(form.lines());
        var tasks = List.of(task.id());
        var rows = db.rows(tasks, true);
        var actual = quantities(rows, db.delivered(tasks, true)).get(batch.shipmentNo());
        if (actual == null) {
            throw BizException.stateConflict("配送明细与履约记录不符，请核对实发批次");
        }
        for (var row : rows) {
            Integer shipped = actual.get(row.id());
            if (shipped == null) {
                continue;
            }
            var count = counts.remove(new Source(row.itemKind(), row.lineId()));
            if (count == null || count.acceptedQty() < 0 || count.rejectedQty() < 0
                    || (long) count.acceptedQty() + count.rejectedQty() != shipped) {
                throw BizException.badRequest("每行实签与拒收须合计等于实发件数，短少请先核清");
            }
        }
        if (!counts.isEmpty()) {
            throw BizException.badRequest("存在不属于本批的签收行");
        }
        evidence.bind(actor, form.proofKeys(), "CUSTOMER_ACCEPTANCE", batch.id(), warehouse);
        boolean rejected = form.lines().stream().anyMatch(line -> line.rejectedQty() > 0);
        if (db.acknowledge(batch.id(), rejected, actor) != 1) {
            throw BizException.stateConflict("配送批次状态已变化，请重新核对");
        }
        return new Receipt("QS" + ids.nextId(), batch.shipmentNo(), form.acceptedAt(), form.proofKeys(), form.lines());
    }

    private static Map<Source, Counted> indexed(List<Counted> lines) {
        var counts = new HashMap<Source, Counted>();
        for (var line : lines) {
            if (counts.put(new Source(line.itemKind(), line.lineId()), line) != null) {
                throw BizException.badRequest("同一实发明细不能重复登记");
            }
        }
        return counts;
    }
}
