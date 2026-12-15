package com.rigour.mall.customer.internal;

import com.rigour.mall.customer.api.OrderClubIdentity;
import com.rigour.mall.customer.api.OrderClubKey;
import com.rigour.mall.customer.api.OrderClubReads;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderClubReadsMapper extends OrderClubReads {
    @Override
    List<OrderClubIdentity> clubs(@Param("clubCodes") List<String> clubCodes, @Param("legacyIds") List<Long> legacyIds);

    @Override
    List<OrderClubKey> matchClubKeys(@Param("keyword") String keyword);
}
