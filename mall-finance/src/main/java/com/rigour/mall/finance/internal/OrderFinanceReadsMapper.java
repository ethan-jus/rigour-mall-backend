package com.rigour.mall.finance.internal;

import com.rigour.mall.finance.api.OrderCashPaymentRead;
import com.rigour.mall.finance.api.OrderCollectionsRead;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderInvoiceRead;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.finance.api.OrderRefundRead;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderFinanceReadsMapper extends OrderFinanceReads {
    @Override
    List<OrderInvoiceRead> invoices(@Param("orders") Map<Long, String> orders);

    @Override
    OrderCollectionsRead collections(@Param("orderId") long orderId, @Param("orderNo") String orderNo);

    @Override
    OrderCashPaymentRead cashPayment(@Param("orderId") long orderId, @Param("orderNo") String orderNo);

    @Override
    OrderRefundRead latestRefund(@Param("orderId") long orderId, @Param("orderNo") String orderNo);

    @Override
    List<Long> settledOrdersOnPage(@Param("orders") Map<Long, String> orders);

    @Override
    List<Long> cashPaidOrdersOnPage(@Param("orders") Map<Long, String> orders);

    @Override
    List<Long> outstandingOrdersOnPage(@Param("orders") Map<Long, String> orders);

    @Override
    List<OrderReceivableFact> receivablesOnPage(@Param("orders") Map<Long, String> orders);

    @Override
    List<Long> financialActivityOrders(@Param("orders") Map<Long, String> orders);
}
