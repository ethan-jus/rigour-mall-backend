package com.rigour.mall.trade.api;

/**
 * 现金订单创建时生效的付款时限。
 *
 * @param policyVersionId 生效的交易策略版本 ID，回退到基线缺省时为空。
 * @param policyVersion 交易策略业务版本号，与生效版本 ID 成对冻结，基线缺省时为空。
 * @param paymentTimeoutMinutes 现金订单的付款分钟数。
 */
public record TradePaymentPolicy(Long policyVersionId, String policyVersion, int paymentTimeoutMinutes) {}
