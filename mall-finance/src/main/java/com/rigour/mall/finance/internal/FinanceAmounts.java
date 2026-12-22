package com.rigour.mall.finance.internal;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import java.math.BigDecimal;
import java.util.List;

/** 新增正向账款和发票时按 DECIMAL(18,2) 核对金额，避免数据库舍入或溢出。 */
public final class FinanceAmounts {
    private FinanceAmounts() {}

    public static void requirePositive(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.precision() - (long) amount.scale() > 16
                || amount.stripTrailingZeros().scale() > 2) {
            throw FinanceError.AMOUNT_INVALID.exception();
        }
    }

    /** 申请与登记销项票共用。一张销项票只对应一笔订单，旧申请号按原值比对。 */
    public static BigDecimal invoiceTotal(String requestNo, List<InvoiceAllocation> items) {
        if (requestNo == null || requestNo.isBlank() || items == null || items.isEmpty()) {
            throw FinanceError.ALLOCATION_REQUIRED.exception();
        }
        if (items.size() != 1) throw FinanceError.INVOICE_ORDER_LINK_INVALID.exception();
        var item = items.getFirst();
        if (item == null || !requestNo.equals(item.requestNo()) || !FinanceNumber.validOrder(item.orderNo())) {
            throw FinanceError.ALLOCATION_ORDER_INVALID.exception();
        }
        requirePositive(item.amount());
        return item.amount();
    }
}
