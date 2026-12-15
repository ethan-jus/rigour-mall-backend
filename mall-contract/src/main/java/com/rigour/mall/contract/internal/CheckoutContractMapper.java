package com.rigour.mall.contract.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.contract.api.ContractTemplate;
import com.rigour.mall.contract.internal.model.PendingCheckoutAgreement;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 订单待签约合同持久化。 */
@Mapper
interface CheckoutContractMapper extends BaseMapper<PendingCheckoutAgreement> {
    ContractTemplate active(@Param("templateCode") String templateCode, @Param("lock") boolean lock);
}
