package com.rigour.mall.usecase.trade;

import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.OrderCashPaymentRead;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.trade.api.OrderCollectionGroup;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 批量核对财务后命中筛选条件的单笔订单。
 *
 * @param order 交易域提供的订单结算依据。
 * @param status 现金收款或账期结清后的实际支付状态。
 * @param receivable 对应的应收快照，尚未产生应收时为空。
 */
record OrderPaymentMatch(OrderPaymentCandidate order, OrderPaymentStatus status, OrderReceivableFact receivable) {
    static List<OrderPaymentMatch> matches(OrderFinanceReads finance, OrderReadFilters filters, List<OrderPaymentCandidate> batch) {
        var credits = batch.stream().filter(row -> row.settlementMode() == OrderSettlementMode.CREDIT)
                .collect(Collectors.toMap(OrderPaymentCandidate::id, OrderPaymentCandidate::orderNo));
        // 未放行和已关闭的现金单还可能存在已成功的支付流水。
        var cash = batch.stream().filter(row -> row.settlementMode() == OrderSettlementMode.CASH
                        && row.paidAt() == null && row.paymentStage() != OrderPaymentStage.RELEASED)
                .collect(Collectors.toMap(OrderPaymentCandidate::id, OrderPaymentCandidate::orderNo));
        var receipts = credits.isEmpty() ? Map.<Long, OrderReceivableFact>of()
                : finance.receivablesOnPage(credits).stream()
                        .collect(Collectors.toMap(OrderReceivableFact::orderId, row -> row));
        var paid = cash.isEmpty() ? Map.<String, OrderCashPaymentRead>of()
                : finance.cashPaymentsOnPage(cash).stream().collect(Collectors.toMap(OrderCashPaymentRead::orderNo, p -> p));
        var result = new ArrayList<OrderPaymentMatch>();
        for (var row : batch) {
            var receipt = receipts.get(row.id());
            var status = paymentStatus(row.settlementMode(), row.paymentStage(), row.paidAt(),
                    matchesCash(row, paid.get(row.orderNo())), receipt, row.payableAmount());
            if (filters.paymentStatus() != null && filters.paymentStatus() != status) {
                continue;
            }
            if (filters.collectionGroup() == OrderCollectionGroup.OUTSTANDING
                    && (receipt == null || !("OPEN".equals(receipt.status()) || "PARTIAL_PAID".equals(receipt.status())))) {
                continue;
            }
            if (filters.collectionGroup() == OrderCollectionGroup.SETTLED && status != OrderPaymentStatus.PAID) {
                continue;
            }
            result.add(new OrderPaymentMatch(row, status, receipt));
        }
        return result;
    }

    /** 付款时间按渠道实际到账判断。关单前到账但通知延迟的历史订单仍保留已付事实。 */
    static boolean matchesCash(OrderHead order, OrderCashPaymentRead cash) {
        return cash != null && matchesCash(new OrderPaymentCandidate(order.id(), order.orderNo(), order.settlementMode(),
                order.payableAmount(), order.paymentStage(), order.paidAt(), order.createdAt(), order.closedAt(),
                order.payExpireAt(), order.pricingVersion()), cash);
    }

    private static boolean matchesCash(OrderPaymentCandidate o, OrderCashPaymentRead cash) {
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
    static boolean fullyReduced(OrderReceivableFact bill, BigDecimal original) {
        return bill != null && "CLOSED".equals(bill.status()) && original != null && original.signum() > 0
                && original.compareTo(bill.receivableAmount()) == 0 && bill.receivedAmount().signum() == 0
                && bill.adjustedAmount().compareTo(original) == 0;
    }

    /** 列表、导出和详情共用。收款事实优先，签约放行时间不能证明账期结清。 */
    static OrderPaymentStatus paymentStatus(OrderSettlementMode mode, OrderPaymentStage stage,
                                                    LocalDateTime paidAt, boolean cashPaid, OrderReceivableFact receipt,
                                                    BigDecimal original) {
        if (mode == OrderSettlementMode.CREDIT && fullyReduced(receipt, original)) return OrderPaymentStatus.CANCELED;
        boolean paid = mode == OrderSettlementMode.CASH
                ? cashPaid || stage == OrderPaymentStage.RELEASED || paidAt != null
                : receipt != null && "PAID".equals(receipt.status())
                        && receipt.receivedAmount().signum() > 0 && receipt.adjustedAmount().signum() >= 0
                        && receipt.receivableAmount().compareTo(original) == 0
                        && receipt.receivedAmount().compareTo(original.subtract(receipt.adjustedAmount())) == 0;
        if (paid) {
            return OrderPaymentStatus.PAID;
        }
        return stage == null ? OrderPaymentStatus.CANCELED : OrderPaymentStatus.UNPAID;
    }
}
