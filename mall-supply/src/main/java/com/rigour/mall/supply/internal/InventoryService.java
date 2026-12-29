package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.supply.api.Logistics;
import com.rigour.mall.supply.api.EvidenceStore;
import com.rigour.mall.supply.api.Inventory;
import com.rigour.mall.supply.api.WarehouseDirectory.Option;
import com.rigour.mall.supply.internal.InventoryMapper.Movement;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
@Transactional
class InventoryService implements Inventory {
    private final InventoryMapper db;
    private final WarehouseMapper warehouses;
    private final FulfillmentMapper fulfillment;
    private final IdGenerator ids;
    private final DatabaseLogistics tracking;
    private final EvidenceStore evidence;
    private final ObjectMapper json;

    InventoryService(InventoryMapper db, WarehouseMapper warehouses, IdGenerator ids,
                     EvidenceStore evidence, ObjectMapper json, FulfillmentMapper fulfillment, DatabaseLogistics tracking) {
        this.tracking = tracking;
        this.fulfillment = fulfillment;
        this.db = db;
        this.warehouses = warehouses;
        this.ids = ids;
        this.evidence = evidence;
        this.json = json;
    }

    private void requireActive(Set<Long> units, long warehouseId) {
        if (warehouses.find(units, null, warehouseId, null, 0, 1).stream()
                .noneMatch(w -> "ENABLED".equals(w.status()))) {
            throw BizException.notFound("仓库不存在或不在授权范围内");
        }
    }

    @Transactional(readOnly = true)
    public Source source(Set<Long> units, long warehouseId, long lotId) {
        requireActive(units, warehouseId);
        var result = db.source(warehouseId, lotId);
        if (result == null) {
            throw BizException.notFound("本仓没有该入库批次");
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<Fulfillment> fulfillment(Set<Long> units, long warehouseId) {
        requireActive(units, warehouseId);
        return db.fulfillment(warehouseId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Balance> balances(Set<Long> units, long warehouseId) {
        requireActive(units, warehouseId);
        return db.balances(warehouseId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Entry> ledgerBatch(Set<Long> units, long warehouseId, LedgerFilter filter, Entry cursor, int limit) {
        requireActive(units, warehouseId);
        return db.ledgerBatch(warehouseId, filter, cursor, limit);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ChecklistRow> checklist(Set<Long> units, long warehouseId, Long transferId) {
        requireActive(units, warehouseId);
        var rows = db.checklist(warehouseId, transferId);
        if (transferId != null && rows.isEmpty()) {
            throw BizException.notFound("调拨单不存在或不在授权范围内");
        }
        return rows;
    }

    @Transactional(readOnly = true)
    public Snapshot snapshot(Set<Long> units, long warehouseId) {
        requireActive(units, warehouseId);
        // 一次读取本仓的单头、明细和签收，避免为每张历史调拨单重复查询。
        var lines = db.lines(null, warehouseId).stream().collect(Collectors.groupingBy(Line::orderId));
        var results = db.results(warehouseId).stream().collect(Collectors.groupingBy(Inspection::receiptId));
        var receipts = db.receipts(warehouseId).stream()
                .collect(Collectors.groupingBy(InventoryMapper.ReceiptRow::orderId,
                        Collectors.mapping(r -> new Receipt(r.no(), r.receivedAt(), keys(r.photosJson()),
                                results.getOrDefault(r.id(), List.of())), Collectors.toList())));
        var transfers = db.transfers(warehouseId).stream().map(header -> {
            long id = Long.parseLong(header.id());
            return new Transfer(header, keys(header.photosJson()), lines.getOrDefault(id, List.of()),
                    receipts.getOrDefault(id, List.of()));
        }).toList();
        return new Snapshot(db.balances(warehouseId), db.lots(warehouseId), db.ledger(warehouseId),
                transfers, db.purchaseTransit(warehouseId));
    }

    private List<String> keys(String raw) {
        return raw == null ? List.of() : List.of(json.readValue(raw, String[].class));
    }

    private Option lock(Operator op, long warehouse) {
        var row = warehouses.lockActive(warehouse, op.units());
        if (row == null) {
            throw BizException.notFound("仓库不存在、已停用或不在授权范围内");
        }
        return row;
    }

    // 唯一仓库/SKU 行串行更新。在库不能挪用预占，在途不得为负，流水唯一键冲突回滚整笔。
    void post(Movement m) {
        db.ensureBalance(ids.nextId(), m);
        if (db.changeBalance(m) != 1) {
            throw BizException.stateConflict("可用或在途库存不足，或变更超过库存上限");
        }
        if (db.append(ids.nextId(), m) != 1) {
            throw BizException.stateConflict("未能记录库存流水");
        }
    }

    void inbound(Movement m, String unit, int input, int pack, Long planId) {
        if (m.available() > 0) {
            db.createLot(m, unit, input, pack);
        }
        post(m);
        if (m.available() > 0) {
            replenish(m, planId);
        }
    }

    // 预占时即从可选批次中扣走，出库只冲减占用，避免在库和实发重复扣减。
    void reserveLot(Lot lot, Movement m) {
        if (db.changeLot(m.actor(), m.warehouse(), m.lot(), lot.version(), m.available()) != 1) {
            throw BizException.stateConflict("库存批次已变化");
        }
        post(m);
    }

    // 仓行锁与调拨共用。
    int reserve(long warehouse, long sku, long line, String taskNo, int demand, Long actor) {
        Integer available = db.available(warehouse, sku);
        if (available == null || available == 0) {
            return 0;
        }
        int target = Math.min(available, demand);
        int left = target;
        for (Lot lot : db.availableLots(warehouse, sku)) {
            int qty = Math.min(left, lot.remainingQty());
            long lotId = Long.parseLong(lot.id());
            reserveLot(lot, new Movement(actor, warehouse, sku, "ORDER_RESERVE", taskNo, ids.nextId(),
                    -qty, 0, lotId, null, qty, line));
            left -= qty;
            if (left == 0) {
                return target;
            }
        }
        throw BizException.stateConflict("可用库存缺少足额来源批次，请先核对库存");
    }

    // 优先补回本加急计划的原行，调拨或其他来源的合格件按本仓缺货先后顺序分配。
    private void replenish(Movement m, Long planId) {
        int left = m.available();
        for (var line : fulfillment.waiting(m.warehouse(), m.sku(), planId)) {
            int qty = reserve(m.warehouse(), m.sku(), line.id(), line.taskNo(),
                    Math.min(left, line.missing()), m.actor());
            if (qty <= 0 || fulfillment.replenish(line.id(), qty, m.actor()) != 1) {
                throw BizException.stateConflict("补占数量与订单缺口不一致");
            }
            left -= qty;
            if (left == 0) {
                break;
            }
        }
    }

    // 每笔预占回到原批次。释放可用后再分配给仍在等待的其他任务，不生成新入库批次。
    void release(long warehouse, String taskNo, FulfillmentMapper.Row row) {
        int left = row.reserved();
        for (var allocation : fulfillment.allocations(row.id(), warehouse, row.skuId())) {
            var lot = db.lockLot(warehouse, allocation.lot());
            int qty = allocation.qty();
            if (lot == null || !lot.skuId().equals(Long.toString(row.skuId())) || qty <= 0 || qty > left
                    || db.changeLot(null, warehouse, allocation.lot(), lot.version(), qty) != 1) {
                throw BizException.stateConflict("无法恢复原预占批次，请核对库存");
            }
            var movement = new Movement(null, warehouse, row.skuId(), "ORDER_RELEASE", taskNo, allocation.id(),
                    qty, 0, allocation.lot(), "整单撤销释放预占", -qty, row.id());
            post(movement);
            replenish(movement, null);
            left -= qty;
        }
        if (left != 0) {
            throw BizException.stateConflict("订单预占流水不完整");
        }
    }

    void deduct(long actor, long warehouse, FulfillmentMapper.Row row, String shipmentNo) {
        int left = row.reserved();
        for (var allocation : fulfillment.allocations(row.id(), warehouse, row.skuId())) {
            if (allocation.qty() <= 0 || allocation.qty() > left) {
                throw BizException.stateConflict("订单预占批次数量异常");
            }
            post(new Movement(actor, warehouse, row.skuId(), "ORDER_DEDUCT", shipmentNo, allocation.id(),
                    0, 0, allocation.lot(), null, -allocation.qty(), row.id()));
            left -= allocation.qty();
        }
        if (left != 0) {
            throw BizException.stateConflict("订单预占流水不完整");
        }
    }

    // 必须随采购发货或验收事务提交。拒收只冲销在途，不能形成可用批次。
    @Transactional(propagation = Propagation.MANDATORY)
    public void purchase(long actorId, long warehouseId, long skuId, String bizNo, long itemId,
                         int availableDelta, int transitDelta, int packQty, long planId) {
        String type = transitDelta > 0 ? "PURCHASE_SHIP" : "PURCHASE_IN";
        var move = new Movement(actorId, warehouseId, skuId, type, bizNo, itemId, availableDelta,
                transitDelta, availableDelta > 0 ? ids.nextId() : null, null);
        inbound(move, "PIECE", availableDelta, packQty, planId);
    }

    private String manual(Operator op, long warehouse) {
        lock(op, warehouse);
        long id = ids.nextId();
        db.operation(id, warehouse, op.actor(), op.requestKey());
        return "RK" + id;
    }

    static int pieces(Input line) {
        long qty = (long) line.inputQty() * ("BOX".equals(line.inputUnit()) ? line.packQty() : 1);
        if (qty <= 0 || qty > Integer.MAX_VALUE || line.packQty() <= 0) {
            throw BizException.badRequest("入库件数或箱规超出范围");
        }
        return (int) qty;
    }

    public String receive(Operator op, long warehouse, List<Input> items, String reason) {
        String no = manual(op, warehouse);
        for (Input line : items) {
            var move = new Movement(op.actor(), warehouse, line.skuId(), "MANUAL_IN", no, ids.nextId(),
                    pieces(line), 0, ids.nextId(), reason);
            inbound(move, line.inputUnit(), line.inputQty(), line.packQty(), null);
        }
        return no;
    }

    private Lot change(Operator op, long warehouse, long id, long version, int delta) {
        var lot = db.lockLot(warehouse, id);
        if (lot == null) {
            throw BizException.notFound("库存批次不在本仓");
        }
        if (version != lot.version()) {
            throw BizException.versionConflict("批次余量已更新，请刷新后重试");
        }
        if (db.changeLot(op.actor(), warehouse, id, version, delta) != 1) {
            throw BizException.stateConflict("批次余量不足或超过上限");
        }
        return lot;
    }

    public String adjust(Operator op, long warehouse, long lotId, long version, int delta, String reason) {
        if (delta == 0) {
            throw BizException.badRequest("更正数量不能为零");
        }
        String no = manual(op, warehouse);
        var lot = change(op, warehouse, lotId, version, delta);
        var movement = new Movement(op.actor(), warehouse, Long.parseLong(lot.skuId()), "ADJUST", no,
                lotId, delta, 0, lotId, reason);
        post(movement);
        if (delta > 0) {
            replenish(movement, null);
        }
        return no;
    }

    public String dispatch(Operator op, long fromId, Shipment shipment) {
        long toId = shipment.targetWarehouseId();
        if (fromId == toId) {
            throw BizException.badRequest("调出仓和调入仓不能相同");
        }
        // 双向并发调拨按仓 ID 固定加锁顺序，避免互相等待。任一批次冲突则整单回滚。
        Option first = lock(op, Math.min(fromId, toId));
        Option last = lock(op, Math.max(fromId, toId));
        long id = ids.nextId();
        String no = "DB" + id;
        db.dispatch(id, op.actor(), op.requestKey(), no, fromId < toId ? first : last,
                fromId < toId ? last : first, shipment, json.writeValueAsString(shipment.photoKeys()));
        tracking.warehouse(Logistics.Kind.TRANSFER, no, toId, shipment.carrierName(),
                shipment.trackingNo(), shipment.phoneTail());
        evidence.bind(op.actor(), shipment.photoKeys(), "TRANSFER", id, fromId);
        var selected = new HashSet<Long>();
        for (var row : shipment.items()) {
            if (!selected.add(row.lotId())) {
                throw BizException.badRequest("同一批次不能重复转出");
            }
            var lot = change(op, fromId, row.lotId(), row.version(), -row.qty());
            long item = ids.nextId();
            long sku = Long.parseLong(lot.skuId());
            db.dispatchItem(item, id, lot, row.qty());
            post(new Movement(op.actor(), fromId, sku, "TRANSFER_OUT", no, item, -row.qty(), 0, row.lotId(), null));
            post(new Movement(op.actor(), toId, sku, "TRANSFER_TRANSIT", no, item, 0, row.qty(), null, null));
        }
        return no;
    }

    static int inspected(Inspection row, int pending) {
        long total = (long) row.qualifiedQty() + row.damagedQty() + row.rejectedQty() + row.shortQty();
        if (total <= 0 || total > pending) {
            throw BizException.badRequest("本次办理数量必须大于零且不能超过待收件数");
        }
        if (total != row.qualifiedQty() && (row.reason() == null || row.reason().isBlank())) {
            throw BizException.badRequest("请填写破损、拒收或确认短少的原因");
        }
        return (int) total;
    }

    public String inspect(Operator op, long orderId, long version, List<Inspection> items, List<String> photoKeys) {
        var order = db.lockOrder(orderId);
        if (order == null) {
            throw BizException.notFound("调拨单不存在或不在授权范围内");
        }
        long warehouse = order.warehouse();
        lock(op, warehouse);
        if (version != order.version()) {
            throw BizException.versionConflict("调拨单已更新，请刷新后重试");
        }
        var lines = db.lines(orderId, null).stream().collect(Collectors.toMap(Line::id, Function.identity()));
        long pending = lines.values().stream().mapToLong(Line::pending).sum();
        long id = ids.nextId();
        String no = "QS" + id;
        db.sign(id, op.actor(), op.requestKey(), no, order, json.writeValueAsString(photoKeys));
        evidence.bind(op.actor(), photoKeys, "SIGN", id, warehouse);
        for (var row : items) {
            var line = lines.remove(row.itemId());
            if (line == null) {
                throw BizException.badRequest("调拨行重复或不属于本单");
            }
            int n = inspected(row, line.pending());
            long item = ids.nextId();
            db.signItem(item, id, row, line.skuId());
            int good = row.qualifiedQty();
            var movement = new Movement(op.actor(), warehouse, Long.parseLong(line.skuId()), "TRANSFER_IN",
                    no, item, good, -n, good > 0 ? ids.nextId() : null, row.reason());
            if (line.packQty() == null) {
                throw BizException.stateConflict("历史转出行缺少箱规，请先核对原单");
            }
            inbound(movement, "PIECE", good, line.packQty(), null);
            pending -= n;
        }
        // 未送达数量持续在途，只有显式裁定的短少才结差。
        String status = pending == 0 ? "RECEIVED" : "PARTIAL_RECEIVED";
        if (db.finish(orderId, version, status, op.actor()) != 1) {
            throw BizException.stateConflict("调拨单已办结或已被更新");
        }
        return no;
    }
}
