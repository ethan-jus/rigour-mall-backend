package com.rigour.mall.usecase.supply;

import com.rigour.mall.catalog.api.SkuDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.operations.api.WarehouseStatistics;
import com.rigour.mall.supply.api.WarehouseDirectory.Form;
import com.rigour.mall.supply.api.WarehouseDirectory.Profile;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WarehouseManagement {
    public record Created(String id, String iamUnitId) {}

    private final WarehouseDirectory warehouses;
    private final StaffPlatform staff;
    private final SkuDirectory catalog;
    private final WarehouseStatistics statistics;

    WarehouseManagement(WarehouseDirectory warehouses, StaffPlatform staff, SkuDirectory catalog,
                        WarehouseStatistics statistics) {
        this.statistics = statistics;
        this.warehouses = warehouses;
        this.staff = staff;
        this.catalog = catalog;
    }

    // 授权组织创建/改名与业务仓变更必须原子提交，禁止靠名称推断映射。
    @Transactional
    public Created save(Actor actor, Long id, Long bindUnit, Long version, Form form) {
        if (id == null) {
            if (actor.access().scope("warehouses") != StaffPlatform.Scope.ALL) {
                throw BizException.forbidden("建仓需全局权限");
            }
            if (bindUnit != null && warehouses.mappedUnits(false).contains(bindUnit)) {
                throw BizException.stateConflict("授权单元已经关联仓库");
            }
        } else {
            var units = SupplyAccess.units(actor, "warehouses", "warehouses.edit");
            bindUnit = Long.valueOf(warehouses.get(units, id).iamUnitId());
        }
        long unit = staff.warehouseUnit(actor, bindUnit, form.name(), id == null);
        long saved = warehouses.save(actor.access().id(), id, unit, version, form);
        staff.record(actor, "仓库管理", id == null ? "新建仓库" : "编辑仓库", form.name() + " / " + saved, true);
        return new Created(Long.toString(saved), Long.toString(unit));
    }

    @Transactional
    public void delete(Actor actor, long id, long version) {
        var units = SupplyAccess.units(actor, "warehouses", "warehouses.delete");
        warehouses.delete(units, id, version, actor.access().id());
        if (statistics.references(id)) {
            throw BizException.stateConflict("已有经营统计引用，仓库不可删除");
        }
        staff.record(actor, "仓库管理", "删除误建仓", Long.toString(id), true);
    }

    public Map<Long, String> categories(List<Profile> rows) {
        var ids = rows.stream().flatMap(p -> p.stockedSkus().stream()).distinct().toList();
        return catalog.inventory(ids).stream()
                .collect(Collectors.toMap(SkuDirectory.Sku::id, SkuDirectory.Sku::categoryCode));
    }
}
