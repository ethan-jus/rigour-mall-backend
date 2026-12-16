package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import java.math.BigDecimal;
import java.util.EnumMap;

/** 一次统计当前查询的全部状态，切换页签不改变该查询的各状态笔数。 */
final class LedgerTotals {
    private BigDecimal total = BigDecimal.ZERO;
    private BigDecimal paid = BigDecimal.ZERO;
    private BigDecimal outstanding = BigDecimal.ZERO;
    private long overdue;
    private long pending;
    private final EnumMap<LedgerStatus, Long> counts = new EnumMap<>(LedgerStatus.class);

    void accept(LedgerRow row) {
        total = total.add(row.amount());
        paid = paid.add(row.paidAmount());
        counts.merge(row.status(), 1L, Long::sum);
        if (row instanceof ReceivableRow receipt) {
            if (receipt.overdueDays() > 0) {
                overdue++;
            }
            if (!"CREDIT".equals(receipt.payMode())) {
                return;
            }
        } else if (row instanceof PayableRow payment && payment.invoiceStatus() == InvoiceStatus.PENDING) {
            pending++;
        }
        if (row.status() != LedgerStatus.CLOSED) {
            outstanding = outstanding.add(row.unpaidAmount());
        }
    }

    LedgerSummary summary() {
        return new LedgerSummary(total, paid, outstanding, overdue, pending,
                counts.getOrDefault(LedgerStatus.OPEN, 0L), counts.getOrDefault(LedgerStatus.PARTIAL_PAID, 0L),
                counts.getOrDefault(LedgerStatus.PAID, 0L), counts.getOrDefault(LedgerStatus.CLOSED, 0L));
    }
}
