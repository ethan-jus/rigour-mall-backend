package com.rigour.mall.customer.internal;

import com.rigour.mall.customer.api.CheckoutAddress;
import com.rigour.mall.customer.api.CheckoutClub;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 下单所用的客户域授权查询。 */
@Mapper
interface CheckoutCustomerMapper {
    CheckoutAddress personalAddress(@Param("userId") long userId, @Param("addressId") long addressId,
                                    @Param("lock") boolean lock);

    CheckoutClub club(@Param("userId") long userId, @Param("verifiedPhone") String verifiedPhone,
                      @Param("clubId") long clubId, @Param("lock") boolean lock);

    CheckoutAddress clubAddress(@Param("userId") long userId, @Param("verifiedPhone") String verifiedPhone,
                                @Param("clubId") long clubId, @Param("addressId") long addressId,
                                @Param("lock") boolean lock);
}
