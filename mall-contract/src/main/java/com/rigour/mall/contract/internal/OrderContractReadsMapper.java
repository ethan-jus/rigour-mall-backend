package com.rigour.mall.contract.internal;

import com.rigour.mall.contract.api.OrderAgreementRead;
import com.rigour.mall.contract.api.OrderContractReads;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderContractReadsMapper extends OrderContractReads {
    @Override
    OrderAgreementRead agreement(@Param("orderId") long orderId);
}
