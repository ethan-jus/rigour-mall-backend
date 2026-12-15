package com.rigour.mall.finance.internal;

import com.rigour.mall.finance.api.OrderCashPaymentRead;
import com.rigour.mall.finance.api.OrderCollectionsRead;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderInvoiceRead;
import com.rigour.mall.finance.api.OrderRefundRead;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderFinanceReadsMapper extends OrderFinanceReads {
    @Override
    List<OrderInvoiceRead> invoices(@Param("orderIds") List<Long> orderIds);

    @Override
    OrderCollectionsRead collections(@Param("orderId") long orderId);

    @Override
    OrderCashPaymentRead cashPayment(@Param("orderId") long orderId);

    @Override
    OrderRefundRead latestRefund(@Param("orderId") long orderId);


    @Override
    List<Long> settledOrdersOnPage(@Param("orderIds") List<Long> orderIds);

    @Override
    List<Long> cashPaidOrdersOnPage(@Param("orderIds") List<Long> orderIds);

    @Override
    List<Long> outstandingOrdersOnPage(@Param("orderIds") List<Long> orderIds);
}
