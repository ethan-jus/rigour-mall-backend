package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.CatalogOrderReferences;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 后台货架页专用只读投影，集中读取商品、供应、仓库和订单事实。 */
@Mapper
interface ListingOperationsMapper extends CatalogOrderReferences {
    @Override
    Set<String> orderedListings(@Param("numbers") List<String> numbers);

    @Override
    Set<String> linkedListings(@Param("numbers") List<String> numbers);

    @Override
    Set<String> orderedPromotions(@Param("numbers") List<String> numbers);

    List<ListingSupplierOption> suppliers();

    boolean supplierExists(@Param("supplierCode") String supplierCode);

    List<ListingSkuSupplier> suppliersBySku(@Param("skuCodes") List<String> skuCodes);

    List<ListingOperationalData> metrics(@Param("skuCodes") List<String> skuCodes);
}
