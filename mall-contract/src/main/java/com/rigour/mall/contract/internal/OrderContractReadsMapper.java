package com.rigour.mall.contract.internal;

import com.rigour.mall.contract.api.OrderAgreementFact;
import com.rigour.mall.contract.api.OrderAgreementRead;
import com.rigour.mall.contract.api.OrderContractReads;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderContractReadsMapper extends OrderContractReads {
    @Override
    OrderAgreementRead agreement(@Param("orderNo") String orderNo);

    @Override
    List<OrderAgreementFact> agreementsOnPage(@Param("orders") Map<Long, String> orders);
    @Override
    List<OrderAgreementFact> lockAgreements(@Param("orders") Map<Long, String> orders);
}
