package com.rigour.mall.trade.internal;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface ProductDisableMapper {
    boolean pendingCashPurchase(@Param("productCode") String productCode);
}
