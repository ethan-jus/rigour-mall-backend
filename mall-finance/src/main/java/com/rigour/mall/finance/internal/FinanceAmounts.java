package com.rigour.mall.finance.internal;

import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.foundation.BizException;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;

/** 新增正向账款和发票时按 DECIMAL(18,2) 核对金额，避免数据库舍入或多单合计溢出。 */
public final class FinanceAmounts {
    private FinanceAmounts() {}

    public static void requirePositive(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.precision() - (long) amount.scale() > 16
                || amount.stripTrailingZeros().scale() > 2) {
            throw BizException.stateConflict("金额需大于 0，整数最多 16 位，精确到分");
        }
    }

    /** 申请与登记销项票共用。分摊明细按同一申请、不同订单逐笔相加，旧申请号按原值比对。 */
    public static BigDecimal invoiceTotal(String requestNo, List<InvoiceAllocation> items) {
        if (requestNo == null || requestNo.isBlank() || items == null || items.isEmpty()) {
            throw BizException.stateConflict("开票申请及订单分摊不能为空");
        }
        var orders = new HashSet<String>();
        var total = BigDecimal.ZERO;
        for (var item : items) {
            if (item == null || !requestNo.equals(item.requestNo()) || !FinanceNumber.validOrder(item.orderNo())
                    || !orders.add(item.orderNo())) {
                throw BizException.stateConflict("开票分摊须关联同一申请及规范、互不重复的销售订单号");
            }
            requirePositive(item.amount());
            total = total.add(item.amount());
        }
        requirePositive(total);
        return total;
    }
}
