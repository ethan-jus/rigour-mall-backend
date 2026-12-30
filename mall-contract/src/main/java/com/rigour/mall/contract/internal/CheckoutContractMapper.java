package com.rigour.mall.contract.internal;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.ContractTemplate;
import com.rigour.mall.contract.api.VerifiedMandates;
import com.rigour.mall.contract.api.OrderContractView;
import com.rigour.mall.contract.api.SignedCheckoutAgreement;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 订单合同及签约依据持久化。 */
@Mapper
interface CheckoutContractMapper {
    int registerAuthority(@Param("id") long id, @Param("e") VerifiedMandates.Evidence evidence, @Param("actor") long actor);
    Long matchedAuthority(@Param("e") VerifiedMandates.Evidence evidence);

    SignedCheckoutAgreement lockForCreation(CheckoutContracts.NewOrder order);

    List<ContractTemplate> activeTemplates(@Param("codes") List<String> codes);

    CheckoutContracts.TemplateText preview(@Param("template") ContractTemplate template);

    CheckoutContracts.SigningAuthority authority(@Param("clubCode") String clubCode, @Param("userNo") String userNo,
                                                  @Param("lock") boolean lock);

    int insertSigned(@Param("id") long id, @Param("template") ContractTemplate template,
                     @Param("orderNo") String orderNo, @Param("contractNo") String contractNo,
                     @Param("clubCode") String clubCode, @Param("amount") BigDecimal amount,
                     @Param("days") int days, @Param("dueDate") LocalDate dueDate,
                     @Param("parties") CheckoutContracts.OrderParties parties,
                     @Param("offsets") CheckoutContracts.SectionOffsets offsets,
                     @Param("evidence") SignedCheckoutAgreement evidence);

    OrderContractView forBuyer(@Param("orderNo") String orderNo, @Param("clubCode") String clubCode,
                               @Param("userNo") String userNo, @Param("lock") boolean lock);

    ContractTemplate active(@Param("templateCode") String templateCode, @Param("lock") boolean lock);

    List<CheckoutContracts.SignedOrder> signedOrders(@Param("orderNos") List<String> orderNos);
}
