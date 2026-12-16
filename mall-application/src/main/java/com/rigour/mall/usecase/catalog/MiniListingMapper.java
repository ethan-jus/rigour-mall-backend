package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.dto.ProductSearch;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 沿用后台货架库存读模型，小程序没有供应商、成本和销售明细读取权限。 */
@Mapper
interface MiniListingMapper {
    /** 热门排序使用查询条件和偏移量，普通页面及详情仅汇总对应的在售编号。 */
    List<MiniListingStock> stock(@Param("search") ProductSearch search, @Param("offset") long offset,
                                 @Param("numbers") List<String> numbers);

    /** 只校验选中的省市，避免为匿名选品请求读取完整区县树。 */
    boolean validRegion(@Param("province") String province, @Param("city") String city);
}
