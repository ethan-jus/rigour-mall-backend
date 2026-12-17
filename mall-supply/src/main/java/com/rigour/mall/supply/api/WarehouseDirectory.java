package com.rigour.mall.supply.api;

import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import java.util.Set;

public interface WarehouseDirectory {
    record Option(long id, String name, String address) {}
    record Region(String code, String name, String parentCode, int level) {}
    enum WarehouseType { HQ, REGIONAL }
    record Filter(String keyword, String cityCode, String status, Boolean full,
                  WarehouseType warehouseType, Boolean hasStock) {}
    record Summary(long total, long enabled, long regional, long full) {}
    record Warehouse(String id, String iamUnitId, String warehouseCode, String name, String warehouseType,
                     String ownerName, String contactPhone, String provinceCode, String cityCode,
                     String districtCode, String address, BigDecimal areaM2, LocalDate leaseStart,
                     LocalDate leaseEnd, boolean full, String status, String remark, String coverageMode,
                     long version, long availableQty, long reservedQty, long inTransitQty,
                     Long createdBy, Instant createdAt, Long updatedBy, Instant updatedAt) {}
    record Profile(Warehouse warehouse, List<String> coverageCodes, List<Long> stockedSkus) {}
    record Form(String warehouseCode, String name, String warehouseType, String ownerName,
                String contactPhone, String provinceCode, String cityCode, String districtCode,
                String address, BigDecimal areaM2, LocalDate leaseStart, LocalDate leaseEnd,
                boolean full, String status, String remark, String coverageMode, List<String> coverageCodes) {}

    record Supplier(Long id, String name) {}

    /** 仅用于有权查看的商品行，返回默认供应商名称，不含采购资料。 */
    List<Supplier> suppliers(List<Long> ids);

    /** 查询启用的物流公司名称。 */
    List<String> carriers();

    /** 版本匹配且未发生业务时逻辑删除，冲突返回 409。 */
    void delete(Set<Long> units, long id, long version, long actor);

    /** 从公共区划字典读取启用的省、市、区县。 */
    List<Region> regions();

    /** 返回已有映射，activeOnly 为真时排除停用仓。 */
    Set<Long> mappedUnits(boolean activeOnly);

    /** 用授权单元查可收货业务仓，返回完整收货地址。 */
    List<Option> options(Set<Long> unitIds);

    /** 主档管理允许查询停用仓，业务办理入口必须走 active。 */
    PageResponse<Profile> search(Set<Long> units, Filter filter, int page, int size);

    /** 按页面授权范围统计所有仓。 */
    Summary summary(Set<Long> units);

    /** 按授权单元解出有效业务仓，未映射、停用、越权均返回 404。 */
    Profile byUnit(Set<Long> units, long unitId);

    /** 按业务仓 ID 取主档，越权返回 404。 */
    Warehouse get(Set<Long> units, long id);

    /** 在授权范围内新增或乐观锁更新，校验区划，覆盖与主档一起保存。 */
    long save(long actorId, Long id, long unitId, Long version, Form form);
}
