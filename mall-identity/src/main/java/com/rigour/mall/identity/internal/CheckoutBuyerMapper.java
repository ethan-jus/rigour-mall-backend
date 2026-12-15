package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.CheckoutBuyer;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 查询或锁定小程序会员主档。 */
@Mapper
interface CheckoutBuyerMapper {
    CheckoutBuyer activeBuyer(@Param("userId") long userId, @Param("lock") boolean lock);
}
