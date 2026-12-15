package com.rigour.mall.web.admin;

import com.rigour.mall.supply.api.SupplierDirectory.SupplierOption;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MasterDataMapper {
    record Stock(String productCode, String skuCode, long quantity) {}

    List<Stock> stock(@Param("units") Set<Long> units);

    List<SupplierOption> matching(@Param("productId") Long productId, @Param("name") String name);

    Long lockActiveSupplier(@Param("id") long id);
}
