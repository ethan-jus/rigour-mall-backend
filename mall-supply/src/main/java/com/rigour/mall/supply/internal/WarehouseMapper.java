package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.WarehouseDirectory.Filter;
import com.rigour.mall.supply.api.WarehouseDirectory.Form;
import com.rigour.mall.supply.api.WarehouseDirectory.Option;
import com.rigour.mall.supply.api.WarehouseDirectory.Region;
import com.rigour.mall.supply.api.WarehouseDirectory.Summary;
import com.rigour.mall.supply.api.WarehouseDirectory.Supplier;
import com.rigour.mall.supply.api.WarehouseDirectory.Warehouse;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;

@Mapper
interface WarehouseMapper {
    record Coverage(String id, String code) {}
    record Stock(String id, long skuId) {}

    List<Supplier> suppliers(List<Long> ids);
    List<String> carriers();
    int delete(Set<Long> units, long id, long version, long actor);
    List<Region> regions();
    Set<Long> mappedUnits(boolean activeOnly);
    List<Option> options(Set<Long> units);
    long count(Set<Long> units, Filter f);
    Summary summary(Set<Long> units);
    List<Warehouse> find(Set<Long> units, Filter f, Long id, Long unitId, long offset, int size);
    List<Coverage> coverage(List<String> ids);
    List<Stock> stock(List<String> ids);
    int insert(long actor, long id, long unit, String code, Form f);
    int update(long actor, long id, long unit, long version, Form f);
    int clearCoverage(long id);
    int cover(long id, long warehouse, String code, long actor);
    Option lockActive(long id, Set<Long> units);
}
