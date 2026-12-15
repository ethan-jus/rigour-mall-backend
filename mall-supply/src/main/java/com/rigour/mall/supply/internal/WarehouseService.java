package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.supply.api.WarehouseDirectory;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class WarehouseService implements WarehouseDirectory {
    private final WarehouseMapper db;
    private final IdGenerator ids;

    WarehouseService(WarehouseMapper db, IdGenerator ids) {
        this.db = db;
        this.ids = ids;
    }

    public List<Supplier> suppliers(List<Long> ids) {
        return ids.isEmpty() ? List.of() : db.suppliers(ids);
    }

    public List<String> carriers() {
        return db.carriers();
    }

    @Transactional
    public void delete(Set<Long> units, long id, long version, long actor) {
        var warehouse = get(units, id);
        if (warehouse.version() != version) {
            throw BizException.versionConflict("仓库资料已更新，请刷新后再试");
        }
        if (db.delete(units, id, version, actor) != 1) {
            throw BizException.stateConflict("仓库已有业务引用或版本已更新，无法删除");
        }
    }

    public List<Region> regions() {
        return db.regions();
    }

    public Set<Long> mappedUnits(boolean activeOnly) {
        return db.mappedUnits(activeOnly);
    }

    public List<Option> options(Set<Long> unitIds) {
        return db.options(unitIds);
    }

    public Summary summary(Set<Long> units) {
        return db.summary(units);
    }

    public PageResponse<Profile> search(Set<Long> units, Filter filter, int page, int size) {
        PageResponse.validate(page, size);
        var rows = db.find(units, filter, null, null, (long) (page - 1) * size, size);
        return PageResponse.of(profiles(rows), db.count(units, filter), page, size);
    }

    private List<Profile> profiles(List<Warehouse> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        var keys = rows.stream().map(Warehouse::id).toList();
        var coverage = db.coverage(keys).stream().collect(Collectors.groupingBy(
                WarehouseMapper.Coverage::id, Collectors.mapping(WarehouseMapper.Coverage::code, Collectors.toList())));
        var skus = db.stock(keys).stream().collect(Collectors.groupingBy(
                WarehouseMapper.Stock::id, Collectors.mapping(WarehouseMapper.Stock::skuId, Collectors.toList())));
        return rows.stream().map(w -> new Profile(w, coverage.getOrDefault(w.id(), List.of()),
                skus.getOrDefault(w.id(), List.of()))).toList();
    }

    public Profile byUnit(Set<Long> units, long unitId) {
        return profiles(db.find(units, null, null, unitId, 0, 1)).stream().findFirst()
                .orElseThrow(() -> BizException.notFound("仓库未建档、已停用或不在授权范围内"));
    }

    public Warehouse get(Set<Long> units, long id) {
        return db.find(units, null, id, null, 0, 1).stream().findFirst()
                .orElseThrow(() -> BizException.notFound("仓库不存在或不在授权范围内"));
    }

    @Transactional
    public long save(long actorId, Long id, long unitId, Long version, Form form) {
        var coverage = validate(form);
        long key = id == null ? ids.nextId() : id;
        if (id == null) {
            String code = form.warehouseCode();
            db.insert(actorId, key, unitId, code == null || code.isBlank() ? "WH" + key : code.strip(), form);
        } else {
            if (version == null || version < 1) {
                throw BizException.badRequest("请提供仓库版本");
            }
            // 先抢占主档版本，失败不能清空旧覆盖，IAM 单元变更也一起回滚。
            if (db.update(actorId, key, unitId, version, form) != 1) {
                throw BizException.versionConflict("仓库已更新，请刷新后重试");
            }
            db.clearCoverage(key);
        }
        for (String code : coverage) {
            db.cover(ids.nextId(), key, code, actorId);
        }
        return key;
    }

    private Set<String> validate(Form f) {
        if (f.leaseStart() != null && f.leaseEnd() != null && f.leaseEnd().isBefore(f.leaseStart())) {
            throw BizException.badRequest("租期结束日不能早于起租日");
        }
        var regions = db.regions().stream().collect(Collectors.toMap(Region::code, Function.identity()));
        Region city = region(regions, f.cityCode(), 2);
        Region district = region(regions, f.districtCode(), 3);
        region(regions, f.provinceCode(), 1);
        if (!f.cityCode().equals(district.parentCode()) || !f.provinceCode().equals(city.parentCode())) {
            throw BizException.badRequest("仓库所在地的省市区不匹配");
        }
        if ("ALL".equals(f.coverageMode())) {
            return Set.of();
        }
        if (f.coverageCodes() == null || f.coverageCodes().isEmpty()) {
            throw BizException.badRequest("自定义覆盖范围至少选择一个省或市");
        }
        var codes = new LinkedHashSet<>(f.coverageCodes());
        for (String code : codes) {
            Region r = regions.get(code);
            if (r == null || r.level() != 1 && r.level() != 2) {
                throw BizException.badRequest("请选择有效省市作为覆盖范围");
            }
            if (r.level() == 2) {
                region(regions, r.parentCode(), 1);
            }
        }
        codes.removeIf(code -> regions.get(code).level() == 2 && codes.contains(regions.get(code).parentCode()));
        return codes;
    }

    private Region region(Map<String, Region> regions, String code, int level) {
        var region = regions.get(code);
        if (region == null || region.level() != level) {
            throw BizException.badRequest("区划不存在或已停用，请重新选择");
        }
        return region;
    }
}
