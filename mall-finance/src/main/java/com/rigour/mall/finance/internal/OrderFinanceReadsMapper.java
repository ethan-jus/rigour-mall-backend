package com.rigour.mall.finance.internal;

import com.rigour.mall.finance.api.MemberInvoiceRead;
import com.rigour.mall.finance.api.OrderCashPaymentRead;
import com.rigour.mall.finance.api.OrderCollectionsRead;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderInvoiceRead;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.finance.api.OrderRefundHistory;
import com.rigour.mall.finance.api.OrderRefundRead;
import com.rigour.mall.finance.api.OrderRefundSummary;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderFinanceReadsMapper extends OrderFinanceReads {
    @Override
    List<OrderInvoiceRead> invoices(@Param("orders") Map<Long, String> orders);

    @Override
    List<MemberInvoiceRead> memberInvoices(@Param("userNo") String userNo, @Param("clubCode") String clubCode,
                                           @Param("offset") long offset);

    @Override
    OrderCollectionsRead collections(@Param("orderNo") String orderNo);

    @Override
    OrderCashPaymentRead cashPayment(@Param("orderNo") String orderNo);

    @Override
    List<OrderRefundHistory> refunds(@Param("orderNo") String orderNo);

    @Override
    List<OrderRefundSummary> refundsOnPage(@Param("orders") Map<Long, String> orders);

    @Override
    OrderRefundRead latestRefund(@Param("orderNo") String orderNo);

    @Override
    List<Long> settledOrdersOnPage(@Param("orders") Map<Long, String> orders);

    @Override
    List<OrderCashPaymentRead> cashPaymentsOnPage(@Param("orders") Map<Long, String> orders);

    @Override
    List<Long> outstandingOrdersOnPage(@Param("orders") Map<Long, String> orders);

    @Override
    List<OrderReceivableFact> receivablesOnPage(@Param("orders") Map<Long, String> orders);

    @Override
    List<Long> financialActivityOrders(@Param("orders") Map<Long, String> orders);

    @Override
    List<Long> cashPaymentAttempts(@Param("orders") Map<Long, String> orders);
}
