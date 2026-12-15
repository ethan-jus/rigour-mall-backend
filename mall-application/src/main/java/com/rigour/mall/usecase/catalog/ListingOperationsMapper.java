package com.rigour.mall.usecase.catalog;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 后台货架页专用只读投影，集中读取商品、供应、仓库和订单事实。 */
@Mapper
interface ListingOperationsMapper {
    List<ListingSupplierOption> suppliers();

    boolean supplierExists(@Param("supplierCode") String supplierCode);

    List<ListingSkuSupplier> suppliersBySku(@Param("skuCodes") List<String> skuCodes);

    List<ListingOperationalData> metrics(@Param("skuCodes") List<String> skuCodes);
}
