package com.rigour.mall.contract.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.contract.api.ContractTemplate;
import com.rigour.mall.contract.api.OrderContractView;
import com.rigour.mall.contract.internal.model.PendingCheckoutAgreement;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 订单待签约合同持久化。 */
@Mapper
interface CheckoutContractMapper extends BaseMapper<PendingCheckoutAgreement> {
    List<ContractTemplate> activeTemplates(@Param("codes") List<String> codes);

    com.rigour.mall.contract.api.CheckoutContracts.TemplateText preview(@Param("template") ContractTemplate template);

    OrderContractView forBuyer(@Param("orderNo") String orderNo, @Param("clubCode") String clubCode,
                               @Param("userNo") String userNo, @Param("lock") boolean lock);

    ContractTemplate active(@Param("templateCode") String templateCode, @Param("lock") boolean lock);

    List<com.rigour.mall.contract.api.CheckoutContracts.SignedOrder> signedOrders(@Param("orderNos") List<String> orderNos);
}
