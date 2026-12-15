package com.rigour.mall.finance.api;

import java.util.List;
import java.util.Map;

/**
 * 仅查询已授权的订单。批量参数以内部 ID 映射销售订单号，结果按原授权 ID 归集。
 * 只有未留存编号的历史记录允许按 ID 关联。
 */
public interface OrderFinanceReads {
    /** 按已授权订单查询有效开票申请与票据。 */
    List<OrderInvoiceRead> invoices(Map<Long, String> orders);

    /** 读取订单实际应收记录，未生成时为空。 */
    OrderCollectionsRead collections(long orderId, String orderNo);

    /** 读取商城现金订单 CNY 已到账流水。 */
    OrderCashPaymentRead cashPayment(long orderId, String orderNo);

    /** 读取订单最近退款流水，未退款时为空。 */
    OrderRefundRead latestRefund(long orderId, String orderNo);

    /** 批量确认当前页订单中已核销结清的应收记录。 */
    List<Long> settledOrdersOnPage(Map<Long, String> orders);

    /** 按订单号批量查询至少有一条商城 CNY 核验到账流水的订单。 */
    List<Long> cashPaidOrdersOnPage(Map<Long, String> orders);

    /** 按订单号批量查询已生成应收且未结清的账期订单。 */
    List<Long> outstandingOrdersOnPage(Map<Long, String> orders);

    /** 按当前授权订单批查真实应收记录。 */
    List<OrderReceivableFact> receivablesOnPage(Map<Long, String> orders);

    /** 批查已有款项、支付尝试、发票或退款事实的订单，供后台保护成交资料。 */
    List<Long> financialActivityOrders(Map<Long, String> orders);

}
