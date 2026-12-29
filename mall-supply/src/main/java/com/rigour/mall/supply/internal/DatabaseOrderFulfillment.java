package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.supply.api.FulfillmentCatalog;
import com.rigour.mall.supply.api.FulfillmentCatalog.Product;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.supply.api.StockPlans.Demand;
import com.rigour.mall.supply.api.WarehouseDirectory.Option;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseOrderFulfillment implements OrderFulfillment {
    private final FulfillmentMapper db;
    private final FulfillmentRequests requests;
    private final FulfillmentCatalog catalog;
    private final WarehouseMapper warehouses;
    private final InventoryService inventory;
    private final StockPlanMapper plans;
    private final IdGenerator ids;

    DatabaseOrderFulfillment(FulfillmentMapper db, FulfillmentRequests requests, FulfillmentCatalog catalog,
                             WarehouseMapper warehouses, InventoryService inventory, StockPlanMapper plans,
                             IdGenerator ids) {
        this.db = db;
        this.requests = requests;
        this.catalog = catalog;
        this.warehouses = warehouses;
        this.inventory = inventory;
        this.plans = plans;
        this.ids = ids;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Progress createFulfillment(Create command) {
        if (command == null || command.lines() == null || command.lines().isEmpty()) {
            throw BizException.badRequest("放行必须包含全部订单行");
        }
        validateOrder(command.orderNo());
        var seen = new HashSet<String>();
        for (Line line : command.lines()) {
            if (line == null || !("SALE".equals(line.itemKind()) || "GIFT".equals(line.itemKind()))
                    || line.lineId() <= 0 || line.quantity() <= 0 || line.skuCode() == null
                    || line.skuCode().isBlank() || line.skuCode().length() > 64
                    || !seen.add(line.itemKind() + line.lineId())) {
                throw BizException.badRequest("订单行类型、编号、规格或数量无效，或存在重复行");
            }
        }
        // 同仓同规格先分配实购、再分配赠品，同类按来源行号稳定处理。重试调换行序不改变分配。
        var lines = command.lines().stream()
                .sorted(Comparator.comparing((Line line) -> "GIFT".equals(line.itemKind()))
                        .thenComparingLong(Line::lineId))
                .toList();
        var sorted = new Create(command.orderNo(), command.requestKey(), lines);
        return requests.run("CREATE", sorted.requestKey(), sorted.orderNo(), null, sorted,
                Progress.class, () -> accept(sorted)).data();
    }

    private Progress accept(Create command) {
        if (db.existing(command.orderNo())) {
            throw BizException.stateConflict("该订单已有仓库任务，请先核对原单");
        }
        for (Line line : command.lines()) {
            if (line.defaultWarehouseCode() == null || line.defaultWarehouseCode().isBlank()) {
                throw BizException.stateConflict("订单行缺少成交时的发货仓");
            }
        }
        var products = catalog.products(command.lines().stream().map(Line::skuCode).distinct().toList());
        var groups = command.lines().stream().collect(Collectors.groupingBy(Line::defaultWarehouseCode));
        var destinations = db.destinations(List.copyOf(groups.keySet()));
        if (destinations.size() != groups.size()) {
            throw BizException.stateConflict("默认发货仓不存在或已停用");
        }
        var locked = new LinkedHashMap<String, Option>();
        // 按业务仓 ID 加锁，与调拨顺序一致。成交时的逐行分仓是唯一依据，不重新匹配收货城市。
        for (var destination : destinations) {
            Option warehouse = warehouses.lockActive(destination.id(), Set.of(destination.unit()));
            if (warehouse == null || !groups.containsKey(destination.code())) {
                throw BizException.stateConflict("默认发货仓已变更或已停用");
            }
            locked.put(destination.code(), warehouse);
        }
        // 先锁齐所有仓，再访问可能为空的余额索引，防止另一仓入库与当前事务交叉等待。
        var result = new ArrayList<LineProgress>();
        for (var entry : locked.entrySet()) {
            Option warehouse = entry.getValue();
            long task = ids.nextId();
            String taskNo = "CK" + task;
            db.task(task, taskNo, command.orderNo(), warehouse.id());
            for (Line line : groups.get(entry.getKey())) {
                Product product = products.get(line.skuCode());
                if (product == null) {
                    throw BizException.stateConflict("成交规格不可用，请核对商品资料");
                }
                long id = ids.nextId();
                int qty = inventory.reserve(warehouse.id(), product.id(), id, taskNo, line.quantity(), null);
                int missing = line.quantity() - qty;
                Long plan = missing == 0 ? null : urgent(warehouse, product, missing);
                db.line(id, task, line, product, qty, plan);
                result.add(new LineProgress(line.itemKind(), line.lineId(), taskNo, entry.getKey(),
                        line.quantity(), qty, missing, 0, plan == null ? null : "BH" + plan));
            }
        }
        return progress(command.orderNo(), List.copyOf(result));
    }

    private long urgent(Option warehouse, Product product, int missing) {
        long plan = ids.nextId();
        db.urgent(plan, YearMonth.now(ZoneId.of("Asia/Shanghai")).toString(), warehouse);
        var demand = new Demand(product.id(), product.code(), product.spec(), product.productCode(),
                product.name(), product.category(), "PIECE", missing, product.packQty(), null,
                warehouse.id(), warehouse.name(), warehouse.address(), product.imageKey());
        plans.insertItem(ids.nextId(), plan, demand, missing, missing);
        return plan;
    }

    @Override
    @Transactional(readOnly = true)
    public Progress getFulfillmentProgress(String orderNo) {
        validateOrder(orderNo);
        var lines = db.progress(orderNo);
        if (lines.isEmpty() && db.cancelled(orderNo)) {
            return new Progress(orderNo, Stage.CANCELLED, List.of());
        }
        if (lines.isEmpty() && db.existing(orderNo)) {
            throw BizException.stateConflict("历史任务缺少成交行，无法核对履约进度");
        }
        return progress(orderNo, lines);
    }

    private static Progress progress(String orderNo, List<LineProgress> lines) {
        Stage stage;
        if (lines.isEmpty()) {
            stage = Stage.NOT_STARTED;
        } else if (lines.stream().allMatch(l -> l.shippedQty() == l.quantity())) {
            stage = Stage.SHIPPED;
        } else if (lines.stream().anyMatch(l -> l.shippedQty() > 0)) {
            stage = Stage.PARTIAL_SHIPPED;
        } else if (lines.stream().anyMatch(l -> l.shortageQty() > 0)) {
            stage = Stage.WAITING_STOCK;
        } else {
            stage = Stage.READY_TO_SHIP;
        }
        return new Progress(orderNo, stage, lines);
    }

    private static void validateOrder(String orderNo) {
        if (orderNo == null || !orderNo.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,31}")) {
            throw BizException.badRequest("订单号格式无效");
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelFulfillment(Cancel command) {
        if (command == null || command.reason() == null || command.reason().isBlank() || command.reason().length() > 500) {
            throw BizException.badRequest("请填写 500 字以内的撤销原因");
        }
        validateOrder(command.orderNo());
        requests.run("CANCEL", command.requestKey(), command.orderNo(), null, command, Cancel.class,
                () -> cancel(command));
    }

    private Cancel cancel(Cancel command) {
        String order = command.orderNo();
        var targets = db.targets(order);
        if (targets.isEmpty()) {
            throw BizException.stateConflict("订单未接单，不能撤销履约");
        }
        // 采购登记和验收先锁计划再锁仓，撤销顺序保持一致。已批准计划仍可按原单办理。
        targets.stream().map(FulfillmentMapper.Target::planId).filter(Objects::nonNull)
                .distinct().sorted().forEach(db::stopPending);
        var tasks = new LinkedHashMap<Long, FulfillmentMapper.Target>();
        for (var target : targets) {
            if (tasks.putIfAbsent(target.id(), target) == null && db.lockWarehouse(target.warehouse()) == null) {
                throw BizException.stateConflict("履约仓不可用，请核对原任务");
            }
        }
        // 先停整单，再释放，防止预占立即被同单的另一行抢回。任一批已发则全部回滚。
        if (db.existingShipment(order) != null || db.cancelTasks(order) != tasks.size()) {
            throw BizException.stateConflict("订单已出库或任务状态不允许整单撤销");
        }
        var rows = db.rows(List.copyOf(tasks.keySet()), true);
        if (rows.stream().map(FulfillmentMapper.Row::taskId).distinct().count() != tasks.size()) {
            throw BizException.stateConflict("历史任务缺少履约来源行，不能自动撤销");
        }
        for (var row : rows) {
            if (row.shipped() != 0 || db.clearReservation(row.id(), row.reserved()) != 1) {
                throw BizException.stateConflict("履约行已发货或预占发生变化");
            }
            var task = tasks.get(row.taskId());
            inventory.release(task.warehouse(), task.taskNo(), row);
        }
        return command;
    }
}
