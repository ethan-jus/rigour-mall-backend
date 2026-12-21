package com.rigour.mall.usecase.trade;

import com.rigour.mall.finance.api.OrderCashPaymentRead;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderPaymentStage;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

/** 订单现金支付与整单退款事实的共享判定，供订单查询和首页热销统计复用。 */
public final class OrderPaymentFacts {
    private OrderPaymentFacts() {}

    /** 现金单已支付：有支付放行时间、已放行，或渠道成功流水与金额、报价版本及关单时效吻合。 */
    public static boolean cashPaid(OrderPaymentCandidate order, OrderCashPaymentRead cash) {
        return order.paidAt() != null || order.paymentStage() == OrderPaymentStage.RELEASED
                || matchesCash(order, cash);
    }

    /** 付款时间按渠道实际到账判断。关单前到账但通知延迟的历史订单仍保留已付事实。 */
    static boolean matchesCash(OrderPaymentCandidate o, OrderCashPaymentRead cash) {
        return cash != null && o.orderNo().equals(cash.orderNo()) && cash.payments() == 1
                && FinanceNumber.validExternalSerial(cash.channelTransactionNo())
                && cash.paidAmount().signum() > 0 && cash.paidAmount().compareTo(o.payableAmount()) == 0
                && Objects.equals(o.pricingVersion(), cash.pricingVersion())
                && cash.paidAt() != null && o.createdAt() != null && !cash.paidAt().isBefore(o.createdAt())
                && !cash.paidAt().isAfter(cash.checkedAt())
                && (o.payExpireAt() == null || !cash.paidAt().isAfter(o.payExpireAt()))
                && (o.paymentStage() != null || o.closedAt() != null && cash.paidAt().isBefore(o.closedAt()));
    }

    /** 全部退货关闭原应收独立于真实收款。金额不平、只有关账标记均不能推断已经冲减。 */
    public static boolean fullyReduced(OrderReceivableFact bill, BigDecimal original) {
        return bill != null && "CLOSED".equals(bill.status()) && original != null && original.signum() > 0
                && original.compareTo(bill.receivableAmount()) == 0 && bill.receivedAmount().signum() == 0
                && bill.adjustedAmount().compareTo(original) == 0;
    }

    /** 现金单退款汇总已达订单应付，视为全额退款完成。 */
    public static boolean fullyRefunded(BigDecimal refundedAmount, BigDecimal payable) {
        return refundedAmount != null && payable != null && payable.signum() > 0
                && refundedAmount.compareTo(payable) >= 0;
    }
}
