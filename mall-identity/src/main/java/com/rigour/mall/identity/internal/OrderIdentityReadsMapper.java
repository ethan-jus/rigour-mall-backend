package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.OrderBuyerIdentity;
import com.rigour.mall.identity.api.OrderBuyerKey;
import com.rigour.mall.identity.api.OrderDisplayName;
import com.rigour.mall.identity.api.OrderIdentityReads;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderIdentityReadsMapper extends OrderIdentityReads {
    @Override
    List<OrderBuyerIdentity> buyers(@Param("userNos") List<String> userNos, @Param("legacyIds") List<Long> legacyIds);

    @Override
    List<OrderBuyerKey> matchBuyerKeys(@Param("keyword") String keyword);

    @Override
    List<OrderDisplayName> staffNames(@Param("ids") List<Long> ids);
}
