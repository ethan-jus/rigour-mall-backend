package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.finance.api.ledger.LedgerGroup;
import com.rigour.mall.finance.api.ledger.OpenReceivable;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.EnumMap;

/** 页签统计忽略当前收付款状态，金额、逾期和明确待开的进项票只汇总全部匹配行，均不受分页影响。 */
final class LedgerTotals {
    private BigDecimal total = BigDecimal.ZERO;
    private BigDecimal paid = BigDecimal.ZERO;
    private BigDecimal outstanding = BigDecimal.ZERO;
    private long overdue;
    private long pending;
    private final EnumMap<LedgerStatus, Long> counts = new EnumMap<>(LedgerStatus.class);
    private final LedgerStatus status;

    LedgerTotals(LedgerStatus status) {
        this.status = status;
    }

    void addGroup(LedgerGroup group, boolean receivable) {
        counts.put(group.status(), group.count());
        if (status != null && group.status() != status) return;
        total = total.add(group.amount());
        paid = paid.add(group.paid());
        pending += group.pending();
        if (!receivable && group.status() != LedgerStatus.CLOSED) {
            outstanding = outstanding.add(group.amount().subtract(group.paid()));
        }
    }

    void addCredit(OpenReceivable row, LocalDate today, boolean released) {
        outstanding = outstanding.add(row.unpaid());
        // 账期只支持整单核销。部分到账的历史单保留实际余额，与详情一致，不按正常未收单计算逾期。
        if (released && row.open() && row.unpaid().signum() > 0 && row.unpaid().compareTo(row.amount()) == 0
                && row.dueDate() != null && row.dueDate().isBefore(today)) {
            overdue++;
        }
    }

    long count() {
        return status == null ? counts.values().stream().mapToLong(Long::longValue).sum() : counts.getOrDefault(status, 0L);
    }

    /** 返回该行是否同时满足当前收付款状态。 */
    boolean accept(LedgerRow row) {
        counts.merge(row.status(), 1L, Long::sum);
        if (status != null && row.status() != status) return false;
        total = total.add(row.amount());
        paid = paid.add(row.paidAmount());
        if (row instanceof ReceivableRow receipt) {
            if (receipt.overdueDays() > 0) {
                overdue++;
            }
            if (!"CREDIT".equals(receipt.payMode())) {
                return true;
            }
        } else if (row instanceof PayableRow payment && payment.invoiceStatus() == InvoiceStatus.PENDING) {
            pending++;
        }
        if (row.status() != LedgerStatus.CLOSED) {
            outstanding = outstanding.add(row.unpaidAmount());
        }
        return true;
    }

    LedgerSummary summary() {
        return new LedgerSummary(total, paid, outstanding, overdue, pending,
                counts.getOrDefault(LedgerStatus.OPEN, 0L), counts.getOrDefault(LedgerStatus.PARTIAL_PAID, 0L),
                counts.getOrDefault(LedgerStatus.PAID, 0L), counts.getOrDefault(LedgerStatus.CLOSED, 0L));
    }
}
