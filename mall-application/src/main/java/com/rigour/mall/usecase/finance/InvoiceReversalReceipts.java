package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.InvoiceReversals;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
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
        return reopen(actor, receipt, null, null, null);
    }

    /** 恢复必须显式确认撤销版本及净额。首次重开请求重放只读原结果，不得反向恢复。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String reopen(Actor actor, InvoiceReversals.Receipt receipt, String restoreRequestNo,
                         Long restoreVersion, BigDecimal restoreAmount) {
        InvoicePolicy.require(actor, "invoiceDone.reopen");
        var original = reversals.lockReopen(receipt);
        var target = original.reopenedRequestNo();
        InvoiceReversals.Linked previous = null;
        if (restoreRequestNo != null || restoreVersion != null || restoreAmount != null) {
            if (restoreRequestNo == null || !restoreRequestNo.equals(target)
                    || restoreVersion == null || restoreVersion <= 0
                    || restoreAmount == null || restoreAmount.signum() <= 0) {
                throw FinanceError.RED_RECEIPT_CONFLICT.exception();
            }
            previous = reversals.lockLinked(original);
            // 同一轮双击只返回已恢复的申请，撤销第二次后，第一次的旧版本必须被拒绝。
            if ("PENDING".equals(previous.status()) && "REOPEN".equals(previous.lastEvent())
                    && previous.version() - 1 == restoreVersion
                    && previous.totalAmount().compareTo(restoreAmount) == 0 && !previous.hasDocument()) return target;
            if (!"CANCELLED".equals(previous.status()) || !"CANCEL".equals(previous.lastEvent()) || previous.hasDocument()
                    || previous.version() != restoreVersion) throw FinanceError.INVOICE_VERSION_CHANGED.exception();
        } else if (target != null) {
            return target;
        }
        var order = eligibility.lock(original.orderNo(), original.userNo());
        if (original.userNo() == null || !Objects.equals(original.clubCode(), order.clubCode())) {
            throw FinanceError.RED_RECEIPT_CONFLICT.exception();
        }
        var available = eligibility.available(List.of(order), null).get(original.orderNo());
        var amount = available.min(original.amount());
        if (previous != null) {
            if (amount.compareTo(restoreAmount) != 0) throw FinanceError.INVOICE_VERSION_CHANGED.exception();
            var restored = new InvoiceAllocation(target, original.orderNo(), amount);
            reversals.restoreReopen(receipt, restored, previous, actor.access().id());
            return target;
        }
        String no = FinanceNumber.INVOICE_REQUEST.generate(ids.nextId());
        var item = new InvoiceAllocation(no, original.orderNo(), amount);
        reversals.linkReopen(receipt, item, actor.access().id());
        return no;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InvoiceReversals.Result accept(Actor actor, InvoiceReversals.Receipt receipt) {
        InvoicePolicy.require(actor, "invoiceDone.reverse");
        return reversals.record(receipt, actor.access().id());
    }
}
