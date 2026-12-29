package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.ContractTemplate;
import com.rigour.mall.credit.api.CheckoutCredit;
import com.rigour.mall.credit.api.CreditConditions;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import java.util.List;
import java.util.function.Function;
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
    private final MiniOrderApprovals approvals;
    private final SignedContractArchive archive;
    private final ContractReceipts receipts;

    MiniCreditOptionQueries(CheckoutBuyerReads buyers, MiniCheckoutSubjects subjects,
                            CheckoutCredit credit, CheckoutContracts contracts, MiniOrderApprovals approvals,
                            SignedContractArchive archive, ContractReceipts receipts) {
        this.approvals = approvals;
        this.archive = archive;
        this.receipts = receipts;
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
            return withoutAccount(null, null, cashEnabled);
        }
        String id = Long.toString(club.clubId());
        if (!club.creditAllowed() || !MiniCheckoutSubjects.creditRole(club.purchaseRole()) || club.ownerPhone() == null || club.ownerPhone().isBlank()) {
            return withoutAccount(id, club.clubCode(), cashEnabled);
        }
        var terms = credit.options(club.clubCode());
        if (terms.isEmpty()) {
            return withoutAccount(id, club.clubCode(), cashEnabled);
        }
        var account = terms.getFirst();
        var available = account.availableAmount();
        if (available.signum() <= 0) {
            return new MiniCreditOptions(id, club.clubCode(), available, account.creditLimit(), account.usedAmount(),
                    account.frozenAmount(), cashEnabled, fallback, false, null, List.of());
        }
        var codes = terms.stream().map(CreditConditions::templateCode).distinct().toList();
        var versions = contracts.activeTemplates(codes).stream()
                .collect(Collectors.toMap(ContractTemplate::templateCode, Function.identity()));
        var items = terms.stream().filter(term -> versions.containsKey(term.templateCode()))
                .map(term -> {
                    var active = versions.get(term.templateCode());
                    return new MiniCreditOptions.Term(term.termCode(), term.termName(), term.days(),
                            active.templateCode(), active.versionNo(), active.sellerName());
                }).toList();
        String unavailable = items.isEmpty() ? "当前暂无生效的账期合同"
                : subjects.parties(buyer, club, account.creditLimit(), false) == null ? "俱乐部名称、编码或本人采购角色姓名缺失"
                : !approvals.ready() ? "负责人短信验证尚未开通"
                : !archive.ready() || !receipts.ready() ? "合同签署服务尚未就绪" : null;
        String configured = subjects.defaultCode();
        String preferred = items.stream().anyMatch(item -> item.termCode().equals(configured)) ? configured : fallback;
        if (preferred == null && !items.isEmpty()) preferred = items.getFirst().termCode();
        return new MiniCreditOptions(id, club.clubCode(), available, account.creditLimit(), account.usedAmount(),
                account.frozenAmount(), cashEnabled, unavailable == null ? preferred : fallback,
                unavailable == null, unavailable, items);
    }

    private static MiniCreditOptions withoutAccount(String id, String code, boolean cashEnabled) {
        return new MiniCreditOptions(id, code, null, null, null, null,
                cashEnabled, cashEnabled ? "CASH" : null, false, null, List.of());
    }
}
