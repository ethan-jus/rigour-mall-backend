package com.rigour.mall.customer.internal;

import com.rigour.mall.customer.api.CheckoutAddress;
import com.rigour.mall.customer.api.PersonalAddresses.Details;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface PersonalAddressMapper {
    void insert(@Param("userId") long userId, @Param("id") long id, @Param("address") Details address);

    CheckoutAddress lock(@Param("userId") long userId, @Param("id") long id);

    int update(@Param("userId") long userId, @Param("id") long id, @Param("version") long version,
               @Param("address") Details address);

    int delete(@Param("userId") long userId, @Param("id") long id, @Param("version") long version);
}
