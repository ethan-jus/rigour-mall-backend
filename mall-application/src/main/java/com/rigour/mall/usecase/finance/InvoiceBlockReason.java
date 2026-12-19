package com.rigour.mall.usecase.finance;

import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;

/** 后台订单详情和开票校验共用的提示，不改变放行、核销或开票条件。 */
public final class InvoiceBlockReason {
    public static final String AFTER_SALE = "订单有售后正在处理，请在售后结束后申请开票";
    public static final String UNSIGNED = "订单尚未全部签收，请在全部商品签收后申请开票";
    public static final String CASH = "微信支付结果尚未确认，请稍后再申请开票";
    public static final String CREDIT = "财务尚未确认全额收款，请在收款确认后申请开票";
    public static final String CASH_MULTIPLE = "存在多笔微信支付流水，请核对后再申请开票";
    public static final String CREDIT_ADJUSTED = "原应收已全额冲减，无可开票金额";
    public static final String CASH_MISMATCH = "微信到账与原单核销不一致，请核对后再申请开票";
    public static final String REFUND_PENDING = "退款处理中，请在退款结束后申请开票";
    public static final String REFUND_FAILED = "退款未成功或记录异常，请核对退款结果后再申请开票";
    public static final String FULL_REFUND = "订单已全额退款，无可开票金额";
    public static final String ALLOCATION = "发票分摊与申请不一致，请联系财务核对后再申请开票";
    public static final String NO_BALANCE = "该订单已无可开票金额，请查看已有开票申请";

    private InvoiceBlockReason() {}

    public static String unfinished(OrderHead order) {
        return switch (order.workflowStatus()) {
            case CANCELLED -> "订单已取消，无法申请开票";
            case CLOSED -> "订单已关闭，无法申请开票";
            case PENDING_PAY -> "订单尚未确认付款，请在支付成功并全部签收后申请开票";
            case PENDING_SIGN -> "账期合同尚未生效，请在合同生效、全部签收并结清账款后申请开票";
            case TO_SHIP, PARTIAL_SHIPPED, SHIPPED -> UNSIGNED;
            case COMPLETED -> "订单完成状态尚未确认，请刷新后重试";
        };
    }

    public static String unconfirmed(OrderHead order) {
        return order.settlementMode() == OrderSettlementMode.CASH ? CASH : CREDIT;
    }
}
