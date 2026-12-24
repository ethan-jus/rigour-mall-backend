package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.InvoiceReversals;
import com.rigour.mall.foundation.IdGenerator;
import java.util.List;
import java.util.Objects;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 仅内部财务核验源调用。前台更换原件不能触发红冲。 */
@Service
public class InvoiceReversalReceipts {
    private final InvoiceReversals reversals;

    private final InvoiceEligibility eligibility;
    private final IdGenerator ids;

    InvoiceReversalReceipts(InvoiceReversals reversals, InvoiceEligibility eligibility, IdGenerator ids) {
        this.reversals = reversals;
        this.eligibility = eligibility;
        this.ids = ids;
    }

    /** 先保存已发生的红冲，重开失败不得回滚线下事实。只有最后一笔全冲凭据可生成一张新申请。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String reopen(Actor actor, InvoiceReversals.Receipt receipt) {
        InvoicePolicy.require(actor, "invoiceDone.replace");
        var original = reversals.lockReopen(receipt);
        if (original.reopenedRequestNo() != null) return original.reopenedRequestNo();
        var order = eligibility.lock(original.orderNo(), original.userNo());
        if (original.userNo() == null || !Objects.equals(original.clubCode(), order.clubCode())) {
            throw FinanceError.RED_RECEIPT_CONFLICT.exception();
        }
        var available = eligibility.available(List.of(order), null).get(original.orderNo());
        String no = FinanceNumber.INVOICE_REQUEST.generate(ids.nextId());
        var item = new InvoiceAllocation(no, original.orderNo(), available.min(original.amount()));
        reversals.linkReopen(receipt, item, actor.access().id());
        return no;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InvoiceReversals.Result accept(Actor actor, InvoiceReversals.Receipt receipt) {
        InvoicePolicy.require(actor, "invoiceDone.replace");
        return reversals.record(receipt, actor.access().id());
    }
}
