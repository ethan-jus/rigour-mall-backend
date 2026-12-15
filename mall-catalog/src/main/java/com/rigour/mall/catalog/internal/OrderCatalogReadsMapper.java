package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.OrderCatalogReads;
import com.rigour.mall.catalog.api.OrderCatalogReference;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderCatalogReadsMapper extends OrderCatalogReads {
    @Override
    List<OrderCatalogReference> references(@Param("skuCodes") List<String> skuCodes, @Param("legacyIds") List<Long> legacyIds);
}
