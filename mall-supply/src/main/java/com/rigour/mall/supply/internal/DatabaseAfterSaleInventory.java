package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.supply.api.AfterSaleInventory;
import com.rigour.mall.supply.api.FulfillmentCatalog;
import com.rigour.mall.supply.internal.InventoryMapper.AfterSaleReceipt;
import com.rigour.mall.supply.internal.InventoryMapper.ExchangeEntry;
import com.rigour.mall.supply.internal.InventoryMapper.Movement;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.MANDATORY)
class DatabaseAfterSaleInventory implements AfterSaleInventory {
    private record Allocation(List<ExchangeEntry> entries, int quantity, boolean shipped) {}

    private final WarehouseMapper warehouses;
    private final InventoryMapper db;
    private final InventoryService inventory;
    private final FulfillmentCatalog catalog;
    private final IdGenerator ids;

    DatabaseAfterSaleInventory(WarehouseMapper warehouses, InventoryMapper db, InventoryService inventory,
                               FulfillmentCatalog catalog, IdGenerator ids) {
        this.warehouses = warehouses;
        this.db = db;
        this.inventory = inventory;
        this.catalog = catalog;
        this.ids = ids;
    }

    private void lock(Line line) {
        var delivery = line.delivery();
        if (line.quantity() <= 0 || line.quantity() > delivery.quantity()) {
            throw BizException.stateConflict("售后入库数量与原配送不符");
        }
        if (warehouses.lockActive(delivery.warehouseId(), Set.of(delivery.unitId())) == null) {
            throw BizException.stateConflict("原发货仓已停用或归属已变化");
        }
    }

    @Override
    public boolean receive(Line line, boolean exchange, long actor) {
        lock(line);
        var receipts = db.afterSaleReceipts(List.of(line));
        if (!receipts.isEmpty()) {
            if (!receipts.getFirst().matches(line)) {
                throw BizException.stateConflict("售后入库记录与核收明细不符");
            }
            return !exchange || requireAllocation(line).quantity() == line.quantity();
        }
        var delivery = line.delivery();
        var move = new Movement(actor, delivery.warehouseId(), delivery.skuId(), "AFTERSALE_IN",
                line.afterSaleNo(), line.itemId(), line.quantity(), 0, ids.nextId(),
                exchange ? "换货核收入库" : "退货核收入库");
        // 始终按原配送规格和基础件入账。已失效的历史规格仍能退回，按散件记录。
        var product = catalog.products(List.of(delivery.skuCode())).get(delivery.skuCode());
        int pack = product != null && product.id() == delivery.skuId() ? product.packQty() : 1;
        inventory.inbound(move, "PIECE", line.quantity(), pack, null);
        return !exchange || allocate(line, actor);
    }

    @Override
    public boolean reserve(Line line, long actor) {
        lock(line);
        return allocate(line, actor);
    }

    private boolean allocate(Line line, long actor) {
        var held = requireAllocation(line);
        if (held.shipped()) {
            throw BizException.stateConflict("换货已出库，不能再次预占");
        }
        int missing = line.quantity() - held.quantity();
        if (missing == 0) {
            return true;
        }
        long warehouse = line.delivery().warehouseId();
        long sku = line.delivery().skuId();
        Integer available = db.available(warehouse, sku);
        var lots = db.availableLots(warehouse, sku);
        if (available == null || lots.stream().mapToLong(lot -> lot.remainingQty()).sum() != available) {
            throw BizException.stateConflict("库存余额与批次余量不符，请先核对库存");
        }
        // 先按全部锁定批次核对余额，换货再排除同单退回件及其经调拨形成的后续批次。
        var eligible = db.exchangeableLots(warehouse, sku, line.afterSaleNo());
        for (var lot : lots) {
            long lotId = Long.parseLong(lot.id());
            if (!eligible.contains(lotId)) {
                continue;
            }
            int qty = Math.min(missing, lot.remainingQty());
            inventory.reserveLot(lot, new Movement(actor, warehouse, sku, "EXCHANGE_RESERVE", exchangeNo(line),
                    ids.nextId(), -qty, 0, lotId, null, qty, null));
            missing -= qty;
            if (missing == 0) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void ship(Line line, long actor) {
        lock(line);
        var held = requireAllocation(line);
        if (held.quantity() != line.quantity()) {
            throw BizException.stateConflict("换货未备齐，请先补货并重新预占");
        }
        if (held.shipped()) {
            return;
        }
        for (var entry : held.entries()) {
            inventory.post(new Movement(actor, line.delivery().warehouseId(), line.delivery().skuId(),
                    "EXCHANGE_DEDUCT", exchangeNo(line), entry.id(), 0, 0, entry.lot(), null,
                    -entry.reserved(), null));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> receivedItems(List<Line> lines) {
        if (lines.isEmpty()) {
            return Set.of();
        }
        var receipts = db.afterSaleReceipts(lines).stream()
                .collect(Collectors.toMap(AfterSaleReceipt::item, Function.identity()));
        var result = new HashSet<Long>();
        for (var line : lines) {
            var receipt = receipts.get(line.itemId());
            if (receipt != null && receipt.matches(line)) {
                result.add(line.itemId());
            }
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean reserved(Line line) {
        return reservedItems(List.of(line)).contains(line.itemId());
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> reservedItems(List<Line> lines) {
        return exchangeItems(lines, false);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> shippedItems(List<Line> lines) {
        return exchangeItems(lines, true);
    }

    private Set<Long> exchangeItems(List<Line> lines, boolean shipped) {
        var result = new HashSet<Long>();
        // 仓库列表可跨许多订单。仅批量查候选售后行及其换货流水，避免逐行查询和过长的 IN。
        for (int from = 0; from < lines.size(); from += 500) {
            var batch = lines.subList(from, Math.min(from + 500, lines.size()));
            var received = receivedItems(batch);
            var candidates = batch.stream().filter(line -> received.contains(line.itemId())).toList();
            if (candidates.isEmpty()) {
                continue;
            }
            var numbers = candidates.stream().map(DatabaseAfterSaleInventory::exchangeNo).toList();
            var entries = db.exchangeEntries(numbers).stream().collect(Collectors.groupingBy(ExchangeEntry::no));
            for (var line : candidates) {
                var held = allocation(line, entries.getOrDefault(exchangeNo(line), List.of()));
                if (held != null && held.shipped() == shipped && held.quantity() == line.quantity()) {
                    result.add(line.itemId());
                }
            }
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean completed(Line line, boolean exchange) {
        return exchange ? shippedItems(List.of(line)).contains(line.itemId()) : received(line);
    }

    private boolean received(Line line) {
        var receipts = db.afterSaleReceipts(List.of(line));
        return !receipts.isEmpty() && receipts.getFirst().matches(line);
    }

    private Allocation requireAllocation(Line line) {
        var held = received(line) ? allocation(line, db.exchangeEntries(List.of(exchangeNo(line)))) : null;
        if (held == null) {
            throw BizException.stateConflict("换货入库或预占流水异常，请先核对库存");
        }
        return held;
    }

    // 每个预占可以有且只有一笔等量、同批次扣减。缺失入库凭据或部分扣减均不得继续办理。
    private static Allocation allocation(Line line, List<ExchangeEntry> ledger) {
        var entries = new LinkedHashMap<Long, ExchangeEntry>();
        int quantity = 0;
        int deductions = 0;
        for (var entry : ledger) {
            if (!entry.valid() || entry.warehouse() != line.delivery().warehouseId()
                    || entry.sku() != line.delivery().skuId() || line.afterSaleNo().equals(entry.returnNo())) {
                return null;
            }
            if (entry.deduct()) {
                var source = entries.get(entry.item());
                if (source == null || !source.lot().equals(entry.lot()) || entry.reserved() != -source.reserved()) {
                    return null;
                }
                deductions++;
            } else {
                if (entry.reserved() > line.quantity() - quantity) {
                    return null;
                }
                quantity += entry.reserved();
                entries.put(entry.id(), entry);
            }
        }
        if (deductions > 0 && (deductions != entries.size() || quantity != line.quantity())) {
            return null;
        }
        return new Allocation(List.copyOf(entries.values()), quantity, deductions > 0);
    }

    // 每行可跨多个批次、分次补占，业务号按售后行隔离，扣减的业务行 ID 引用预占流水主键。
    private static String exchangeNo(Line line) {
        return line.afterSaleNo() + "-" + line.itemId();
    }
}
