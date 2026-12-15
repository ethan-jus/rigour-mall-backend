package com.rigour.mall.customer.internal;

import com.rigour.mall.customer.api.OrderClubIdentity;
import com.rigour.mall.customer.api.OrderClubReads;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderClubReadsMapper extends OrderClubReads {
    @Override
    List<OrderClubIdentity> clubs(@Param("ids") List<Long> ids);

    @Override
    List<Long> matchClubIds(@Param("keyword") String keyword);
}
