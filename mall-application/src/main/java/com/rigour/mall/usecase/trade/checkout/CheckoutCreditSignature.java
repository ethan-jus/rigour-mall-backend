package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.ContractNumber;
import com.rigour.mall.credit.api.CheckoutCredit;
import com.rigour.mall.trade.api.OrderSubmissionDraft;
import com.rigour.mall.trade.api.TradeCheckoutOrders;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.stereotype.Component;

/** 只在首次生成账期订单时使用。历史订单查询、放行重试不依赖今天的配置或签约密钥。 */
@Component
final class CheckoutCreditSignature implements TradeCheckoutOrders.SignedCreditVerification {
    private final CheckoutCredit credit;
    private final CheckoutContracts contracts;
    private final ContractReceipts receipts;
    private final QuoteTickets tickets;

    CheckoutCreditSignature(CheckoutCredit credit, CheckoutContracts contracts, ContractReceipts receipts, QuoteTickets tickets) {
        this.tickets = tickets;
        this.credit = credit;
        this.contracts = contracts;
        this.receipts = receipts;
    }

    @Override
    public boolean matches(String orderNo, OrderSubmissionDraft draft) {
        if (draft.clubId() == null || draft.creditTermDays() == null || draft.createdAt() == null
                || draft.userNo() == null || draft.quoteTokenHash() == null) {
            return false;
        }
        var term = credit.conditions(draft.clubCode(), draft.termCode(), true);
        if (term == null || !term.termCode().equals(draft.termCode()) || term.days() != draft.creditTermDays()
                || term.availableAmount().compareTo(draft.payableAmount()) < 0) {
            return false;
        }
        var template = contracts.active(term.templateCode(), true);
        if (template == null) {
            return false;
        }
        var due = CreditContractPreview.dueDate(draft.createdAt(), term.days());
        var contractNo = ContractNumber.fromOrderId(draft.reservedOrderId());
        var signed = contracts.lockForCreation(new CheckoutContracts.NewOrder(orderNo, contractNo, draft.clubCode(),
                draft.userNo(), template, draft.payableAmount(), term.days(), due, draft.quoteTokenHash()));
        if (signed == null || !draft.userNo().equals(signed.signerUserNo())
                || !draft.quoteTokenHash().equals(signed.quoteHash())) {
            return false;
        }
        var text = contracts.preview(template);
        if (text == null || !signed.title().equals(text.title())) {
            return false;
        }
        var digest = tickets.digest(template, signed.title(), signed.content(), text.sealFileKey());
        var signedAt = LocalDateTime.ofInstant(signed.signedAt(), ZoneOffset.UTC);
        return !signedAt.isAfter(draft.createdAt()) && due.equals(CreditContractPreview.dueDate(signedAt, term.days()))
                && receipts.matches(contractNo, digest, signed);
    }
}
