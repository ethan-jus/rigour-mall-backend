package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.ContractTemplate;
import com.rigour.mall.credit.api.CheckoutCredit;
import com.rigour.mall.credit.api.CreditConditions;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 复用下单的实名手机号和采购角色判定，仅查询当前档位，不锁额度也不创建预占。 */
@Service
public class MiniCreditOptionQueries {
    private final CheckoutBuyerReads buyers;
    private final MiniCheckoutSubjects subjects;
    private final CheckoutCredit credit;
    private final CheckoutContracts contracts;

    MiniCreditOptionQueries(CheckoutBuyerReads buyers, MiniCheckoutSubjects subjects,
                            CheckoutCredit credit, CheckoutContracts contracts) {
        this.buyers = buyers;
        this.subjects = subjects;
        this.credit = credit;
        this.contracts = contracts;
    }

    @Transactional(readOnly = true)
    public MiniCreditOptions options(long userId, Long clubId) {
        var buyer = buyers.findActiveBuyer(userId);
        var club = subjects.select(buyer, clubId, false);
        boolean cashEnabled = subjects.cashEnabled(false);
        String fallback = cashEnabled ? "CASH" : null;
        if (club == null) {
            return new MiniCreditOptions(null, null, null, cashEnabled, fallback, List.of());
        }
        String id = Long.toString(club.clubId());
        if (!club.creditAllowed() || !MiniCheckoutSubjects.creditRole(club.purchaseRole()) || club.ownerPhone() == null || club.ownerPhone().isBlank()) {
            return new MiniCreditOptions(id, club.clubCode(), null, cashEnabled, fallback, List.of());
        }
        var terms = credit.options(club.clubCode());
        if (terms.isEmpty()) {
            return new MiniCreditOptions(id, club.clubCode(), null, cashEnabled, fallback, List.of());
        }
        var available = terms.getFirst().availableAmount();
        if (available.signum() <= 0) {
            return new MiniCreditOptions(id, club.clubCode(), available, cashEnabled, fallback, List.of());
        }
        var codes = terms.stream().map(CreditConditions::templateCode).distinct().toList();
        var versions = contracts.activeTemplates(codes).stream()
                .collect(Collectors.toMap(ContractTemplate::templateCode, ContractTemplate::versionNo));
        var items = terms.stream().filter(term -> versions.containsKey(term.templateCode()))
                .map(term -> new MiniCreditOptions.Term(term.termCode(), term.termName(), term.days(),
                        term.templateCode(), versions.get(term.templateCode()))).toList();
        String configured = subjects.defaultCode();
        String preferred = items.stream().anyMatch(item -> item.termCode().equals(configured)) ? configured : fallback;
        if (preferred == null && !items.isEmpty()) preferred = items.getFirst().termCode();
        return new MiniCreditOptions(id, club.clubCode(), available, cashEnabled, preferred, items);
    }
}
