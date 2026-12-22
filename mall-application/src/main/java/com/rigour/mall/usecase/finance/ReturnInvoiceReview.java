package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.foundation.BizException;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;

/** 按订单核对已开票金额与退货后差额。只给财务复核金额，不办理红冲、不释放票额。金额均为含税元。 */
final class ReturnInvoiceReview {
    private ReturnInvoiceReview() {}

    /** 只接受已核实的分摊和有效红票。存在待核实票据时不能以零代替。 */
    record Share(InvoiceAllocation original, BigDecimal credited) {}

    record Result(BigDecimal remainingIssued, BigDecimal excess, boolean needsAllocationReview) {}

    /**
     * shares 必须覆盖目标订单的全部已开蓝票（可含同票其他订单）。
     * 净可开额由已核准的订单结果确定，不从原票或仓库收货量推断。
     */
    static Result estimate(String orderNo, BigDecimal netEligible, List<Share> shares) {
        if (orderNo == null || orderNo.isBlank() || shares == null) throw incomplete();
        var requests = new HashSet<String>();
        var issued = BigDecimal.ZERO;
        int effective = 0;
        for (var share : shares) {
            if (share == null || share.original() == null) throw incomplete();
            var line = share.original();
            if (!orderNo.equals(line.orderNo())) continue;
            if (line.requestNo() == null || line.requestNo().isBlank() || !requests.add(line.requestNo())) {
                throw incomplete();
            }
            var original = money(line.amount());
            var remaining = original.subtract(money(share.credited()));
            if (original.signum() == 0 || remaining.signum() < 0) throw incomplete();
            if (remaining.signum() > 0) effective++;
            issued = issued.add(remaining);
        }
        if (requests.isEmpty()) throw incomplete();
        var excess = issued.subtract(money(netEligible)).max(BigDecimal.ZERO).setScale(2);
        // 多张有效票存在差额时，不能擅自指定冲哪一张。
        return new Result(issued, excess, effective > 1 && excess.signum() > 0);
    }

    private static BigDecimal money(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.stripTrailingZeros().scale() > 2) throw incomplete();
        return value.setScale(2);
    }

    private static BizException incomplete() {
        return FinanceError.INVOICE_RETURN_EVIDENCE_MISSING.exception();
    }
}
