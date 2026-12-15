package com.rigour.mall.usecase.trade;

import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderPaymentStatus;

/**
 * 批量核对财务后命中筛选条件的单笔订单。
 *
 * @param order 交易域提供的订单结算依据。
 * @param status 现金收款或账期结清后的实际支付状态。
 * @param receivable 对应的应收快照，尚未产生应收时为空。
 */
record OrderPaymentMatch(OrderPaymentCandidate order, OrderPaymentStatus status, OrderReceivableFact receivable) {}
