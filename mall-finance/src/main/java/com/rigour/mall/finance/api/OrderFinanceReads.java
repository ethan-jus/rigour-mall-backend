package com.rigour.mall.finance.api;

import java.util.List;
import java.util.Map;

/**
 * 仅查询已授权的订单。批量参数以内部 ID 映射销售订单号，结果按原授权 ID 归集。
 * 订单号用于跨域关联，订单主键仅用于归并本次授权查询的结果。
 */
public interface OrderFinanceReads {
    /** 按已授权订单查询有效开票申请与票据。 */
    List<OrderInvoiceRead> invoices(Map<Long, String> orders);

    /** 按已授权的用户或俱乐部编号查询当页开票申请，每次只能指定一种归属范围。 */
    List<MemberInvoiceRead> memberInvoices(String userNo, String clubCode, long offset);

    /** 读取订单实际应收记录，未生成时为空。 */
    OrderCollectionsRead collections(String orderNo);

    /** 读取商城现金订单 CNY 已到账流水。 */
    OrderCashPaymentRead cashPayment(String orderNo);

    /** 按订单号查询商城退款明细，按创建时间和主键倒序。 */
    List<OrderRefundHistory> refunds(String orderNo);

    /** 批量汇总已授权商城订单的退款情况，过滤其他业务同号的流水。 */
    List<OrderRefundSummary> refundsOnPage(Map<Long, String> orders);

    /** 读取订单最近退款流水，未退款时为空。 */
    OrderRefundRead latestRefund(String orderNo);

    /** 批量确认当前页订单中已核销结清的应收记录。 */
    List<Long> settledOrdersOnPage(Map<Long, String> orders);

    /** 按授权订单号批量汇总人民币到账事实，供订单核对金额、报价及关单时刻。 */
    List<OrderCashPaymentRead> cashPaymentsOnPage(Map<Long, String> orders);

    /** 按订单号批量查询已生成应收且未结清的账期订单。 */
    List<Long> outstandingOrdersOnPage(Map<Long, String> orders);

    /** 按当前授权订单批查真实应收记录。 */
    List<OrderReceivableFact> receivablesOnPage(Map<Long, String> orders);

    /** 批查已有款项、支付尝试、发票或退款事实的订单，供后台保护成交资料。 */
    List<Long> financialActivityOrders(Map<Long, String> orders);

    /** 只读改价校验，包含已经关闭和失败的销售订单支付尝试。 */
    List<Long> cashPaymentAttempts(Map<Long, String> orders);

}
