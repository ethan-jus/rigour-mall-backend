package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;

/** 后台订单详情和开票校验共用的提示，不改变放行、核销或开票条件。 */
public final class InvoiceBlockReason {
    public static final String AFTER_SALE = FinanceError.INVOICE_BLOCK_AFTER_SALE.detail();
    public static final String UNSIGNED = FinanceError.INVOICE_BLOCK_UNSIGNED.detail();
    public static final String CASH = FinanceError.INVOICE_BLOCK_CASH.detail();
    public static final String CREDIT = FinanceError.INVOICE_BLOCK_CREDIT.detail();
    public static final String CASH_MULTIPLE = FinanceError.INVOICE_BLOCK_CASH_MULTIPLE.detail();
    public static final String CREDIT_ADJUSTED = FinanceError.INVOICE_BLOCK_CREDIT_ADJUSTED.detail();
    public static final String CASH_MISMATCH = FinanceError.INVOICE_BLOCK_CASH_MISMATCH.detail();
    public static final String REFUND_PENDING = FinanceError.INVOICE_BLOCK_REFUND_PENDING.detail();
    public static final String REFUND_FAILED = FinanceError.INVOICE_BLOCK_REFUND_FAILED.detail();
    public static final String FULL_REFUND = FinanceError.INVOICE_BLOCK_FULL_REFUND.detail();
    public static final String ALLOCATION = FinanceError.INVOICE_BLOCK_ALLOCATION.detail();
    public static final String NO_BALANCE = FinanceError.INVOICE_BLOCK_NO_BALANCE.detail();

    private InvoiceBlockReason() {}

    public static String unfinished(OrderHead order) {
        return unfinishedError(order).detail();
    }

    static FinanceError unfinishedError(OrderHead order) {
        return switch (order.workflowStatus()) {
            case CANCELLED -> FinanceError.INVOICE_BLOCK_CANCELLED;
            case CLOSED -> FinanceError.INVOICE_BLOCK_CLOSED;
            case PENDING_PAY -> FinanceError.INVOICE_BLOCK_PENDING_PAY;
            case PENDING_SIGN -> FinanceError.INVOICE_BLOCK_PENDING_SIGN;
            case TO_SHIP, PARTIAL_SHIPPED, SHIPPED -> FinanceError.INVOICE_BLOCK_UNSIGNED;
            case COMPLETED -> FinanceError.INVOICE_BLOCK_UNCONFIRMED;
        };
    }

    public static String unconfirmed(OrderHead order) {
        return unconfirmedError(order).detail();
    }

    static FinanceError unconfirmedError(OrderHead order) {
        return order.settlementMode() == OrderSettlementMode.CASH
                ? FinanceError.INVOICE_BLOCK_CASH : FinanceError.INVOICE_BLOCK_CREDIT;
    }
}
