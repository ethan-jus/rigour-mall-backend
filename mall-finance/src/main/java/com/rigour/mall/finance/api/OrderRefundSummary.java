package com.rigour.mall.finance.api;

import java.math.BigDecimal;

/**
 * 本页已授权销售订单的退款汇总。多次退款分开统计在途、已退和异常，避免最后一次结果遮盖前次事实。
 *
 * @param orderId 本次授权的订单 ID。
 * @param refundedAmount 退款成功的人民币合计金额。
 * @param pending 是否有尚在途的退款。
 * @param failed 是否有失败、凭据缺失、状态异常或币种不符的退款。
 * @param wechatRefundClosed 是否存在最新轮次有明确关闭凭据的微信退款单。
 * @param refundQueryOnly 是否有原渠道已留凭据、当前轮次待核对且禁止再次投递的退款。
 */
public record OrderRefundSummary(long orderId, BigDecimal refundedAmount, boolean pending, boolean failed,
                                 boolean wechatRefundClosed, boolean refundQueryOnly) {
    public OrderRefundSummary(long orderId, BigDecimal refundedAmount, boolean pending, boolean failed) {
        this(orderId, refundedAmount, pending, failed, false, false);
    }
}
