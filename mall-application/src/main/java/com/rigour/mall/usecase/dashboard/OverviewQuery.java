package com.rigour.mall.usecase.dashboard;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.usecase.dashboard.Overview.*;
import com.rigour.mall.usecase.supply.SupplyAccess;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class OverviewQuery {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final OverviewMapper mapper;

    OverviewQuery(OverviewMapper mapper) {
        this.mapper = mapper;
    }

    private static boolean global(Actor actor, String code) {
        return actor.access().permissions().get(code) == Scope.ALL;
    }

    public Overview read(Actor actor) {
        return snapshot(actor, Instant.now());
    }

    Overview snapshot(Actor actor, Instant now) {
        var start = now.atZone(ZONE).toLocalDate().withDayOfMonth(1).atStartOfDay(ZONE);
        boolean orders = global(actor, "orders");
        boolean products = global(actor, "products");
        boolean clubs = global(actor, "clubs");
        var units = SupplyAccess.optionalUnits(actor, "warehouseDetail");
        var warehouses = units.isEmpty() ? List.<Warehouse>of() : mapper.warehouses(units);
        var rows = warehouses.isEmpty() ? List.<Pending>of() : mapper.pending(units, null, null, orders);
        var byWarehouse = rows.stream().collect(Collectors.groupingBy(Pending::warehouseId));
        var groups = warehouses.stream().map(w -> new Group(w, byWarehouse.getOrDefault(w.id(), List.of()))).toList();
        boolean inventory = products && warehouses.stream().anyMatch(Warehouse::enabled);
        return new Overview(now,
                orders ? mapper.orders(start.toInstant(), start.plusMonths(1).toInstant()) : null,
                global(actor, "receivables") ? mapper.receipts() : null,
                clubs ? mapper.clubs() : null, clubs && orders ? mapper.orderingClubs() : null,
                global(actor, "users") ? mapper.users() : null, products ? mapper.products() : null,
                products && global(actor, "onSale") ? mapper.published() : null,
                global(actor, "suppliers") ? mapper.suppliers() : null,
                orders ? mapper.completedReturns() : null,
                orders || !units.isEmpty() ? mapper.policy() : null,
                units.isEmpty() ? null : mapper.shipments(units),
                units.isEmpty() ? null : groups, inventory ? mapper.inventory(units) : null);
    }

    /** 每次导航和详情重新核对授权单元、业务仓、履约行和未发数量。 */
    public Pending check(Actor actor, long warehouse, long line) {
        var units = SupplyAccess.optionalUnits(actor, "warehouseDetail");
        if (units.isEmpty()) throw unavailable();
        var rows = mapper.pending(units, warehouse, line, global(actor, "orders"));
        if (rows.size() != 1) throw unavailable();
        return rows.getFirst();
    }

    public Detail detail(Actor actor, long warehouse, long line) {
        var row = check(actor, warehouse, line);
        var units = SupplyAccess.units(actor, "warehouseDetail");
        var wh = mapper.warehouses(units).stream().filter(w -> w.id().equals(row.warehouseId()))
                .findFirst().orElseThrow(OverviewQuery::unavailable);
        var goods = mapper.goods(line, global(actor, "orders"), global(actor, "products"));
        boolean verified = goods.verified();
        long unit = Long.parseLong(wh.unitId());
        boolean delivery = SupplyAccess.optionalUnits(actor, "arrivals").contains(unit)
                || SupplyAccess.optionalUnits(actor, "stockPlans", "stockPlans.purchase").contains(unit);
        boolean acceptance = SupplyAccess.optionalUnits(actor, "warehouseDetail", "warehouseDetail.accept").contains(unit);
        return new Detail(wh, row, goods, mapper.images(row.skuCode()),
                verified && global(actor, "receivables") ? mapper.payments(row.orderNo()) : List.of(),
                verified && global(actor, "invoicePending") && global(actor, "invoiceDone")
                        ? mapper.invoices(row.orderNo()) : List.of(),
                mapper.movements(warehouse, line), verified ? mapper.afterSales(line) : List.of(),
                mapper.deliveries(line, delivery, acceptance));
    }

    private static BizException unavailable() {
        return BizException.notFound("该商品已不在本仓待出库列表中，请刷新后查看");
    }
}
