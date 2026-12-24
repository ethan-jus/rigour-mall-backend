package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.contract.api.ContractError;
import com.rigour.mall.contract.api.VerifiedMandates;
import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.trade.ManageOrderSettings;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 可信核验源的内部同步，不从会员昵称、默认店铺或历史订单生成授权。 */
@Service
public class SigningAuthoritySync {
    private final CheckoutBuyerReads buyers;
    private final CheckoutCustomerReads customers;
    private final VerifiedMandates mandates;

    SigningAuthoritySync(CheckoutBuyerReads buyers, CheckoutCustomerReads customers, VerifiedMandates mandates) {
        this.buyers = buyers;
        this.customers = customers;
        this.mandates = mandates;
    }

    /** 会员身份由内部调用方定位，必须与核验原单中的签署人编号及俱乐部同时匹配。 */
    @Transactional
    public boolean accept(Actor actor, long member, VerifiedMandates.Evidence evidence) {
        long operator = ManageOrderSettings.require(actor, "orders.contractTemplates");
        var buyer = buyers.lockActiveBuyer(member);
        if (evidence == null || buyer == null || buyer.phoneVerifiedAt() == null
                || buyer.verifiedPhone() == null || buyer.verifiedPhone().isBlank()
                || buyer.userNo() == null || !buyer.userNo().equals(evidence.signerUserNo())) {
            throw ContractError.AUTHORITY_SUBJECT_MISMATCH.exception();
        }
        var matches = customers.purchaseClubs(member, buyer.verifiedPhone()).stream()
                .filter(c -> c.clubCode().equals(evidence.clubCode())).toList();
        if (matches.size() != 1) throw ContractError.AUTHORITY_SUBJECT_MISMATCH.exception();
        var club = customers.club(member, buyer.verifiedPhone(), matches.getFirst().clubId(), true);
        if (club == null || !club.clubCode().equals(evidence.clubCode()) || !club.creditAllowed()
                || !MiniCheckoutSubjects.creditRole(club.purchaseRole())) {
            throw ContractError.AUTHORITY_SUBJECT_MISMATCH.exception();
        }
        return mandates.accept(evidence, operator);
    }
}
