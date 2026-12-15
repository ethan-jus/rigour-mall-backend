package com.rigour.mall.finance.api;

import java.util.List;

/** 所属领域向订单查询开放的只读数据。 */
public interface OrderFinanceReads {
    /** 按已授权订单查询有效开票申请与票据。 */
    List<OrderInvoiceRead> invoices(List<Long> orderIds);

    /** 读取订单实际应收记录，未生成时为空。 */
    OrderCollectionsRead collections(long orderId);

    /** 读取商城现金订单 CNY 已到账流水。 */
    OrderCashPaymentRead cashPayment(long orderId);

    /** 读取订单最近退款流水，未退款时为空。 */
    OrderRefundRead latestRefund(long orderId);


    /** 批量确认当前页订单中已核销结清的应收记录。 */
    List<Long> settledOrdersOnPage(List<Long> orderIds);

    /** 按订单 ID 批量查询至少有一条商城 CNY 核验到账流水的订单。 */
    List<Long> cashPaidOrdersOnPage(List<Long> orderIds);

    /** 按订单 ID 批量查询已生成应收且未结清的账期订单。 */
    List<Long> outstandingOrdersOnPage(List<Long> orderIds);

    /** 按当前授权订单批查真实应收记录。 */
    List<OrderReceivableFact> receivablesOnPage(List<Long> orderIds);

    /** 批查已有款项、支付尝试、发票或退款事实的订单，供后台保护成交资料。 */
    List<Long> financialActivityOrders(List<Long> orderIds);

}
