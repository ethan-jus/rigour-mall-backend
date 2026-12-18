package com.rigour.mall.usecase.trade;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 采购单据摘要，只提供可展示的状态和金额。
 * @param orderNo 销售订单编号。
 * @param version 取消或催发货时提交的订单版本。
 * @param clubCode 采购俱乐部编码，个人单为空。
 * @param mine 是否本人提交。门店负责人仅能操作自己的订单。
 * @param createdAt 下单时间。
 * @param settlementMode 结算方式。
 * @param paymentStatus 实际支付状态，账期签约不表示结清。
 * @param orderStatus 履约状态，未放行、已取消时为空。
 * @param invoiceStatus 开票状态。
 * @param payableAmount 应付总额，元。
 * @param dueDate 账期应收到期日，现金订单为空。
 * @param paymentDeadlineAt 现金支付截止时间。
 * @param productName 首件商品成交名称。
 * @param quantity 购买总件数，不含赠品。
 * @param lineCount 购买行数。
 * @param termCode 成交时的账期档位编码，现金单或未留存档位时为空。
 * @param creditDays 成交时的账期天数，现金单或未留存天数时为空。
 * @param creditReleased 账期单是否已放行，现金单为空。放行不能代替合同签署凭证。
 * @param outstandingAmount 已放行账期的实际未收金额（元），非账期、未放行或应收异常时为空。
 * @param settledAt 账期足额结清的最后有效核销时间，未结清或无有效核销凭据时为空。
 */
public record MiniOrderSummary(String orderNo, long version, String clubCode, boolean mine, Instant createdAt,
        OrderSettlementMode settlementMode, OrderPaymentStatus paymentStatus, OrderFulfillmentStatus orderStatus,
        InvoiceStatus invoiceStatus, BigDecimal payableAmount, LocalDate dueDate, Instant paymentDeadlineAt,
        String productName, long quantity, long lineCount, String termCode, Integer creditDays,
        Boolean creditReleased, BigDecimal outstandingAmount, Instant settledAt) {}
