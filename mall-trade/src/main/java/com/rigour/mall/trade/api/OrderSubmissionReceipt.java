package com.rigour.mall.trade.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 首次创建时冻结的销售单提交结果。
 *
 * @param orderId 交易域内部订单 ID。
 * @param orderNo 已保存的销售订单业务编号。
 * @param version 首次创建的订单并发版本。
 * @param pricingVersion 初始报价的版本序号。
 * @param settlementMode 创建订单时的结算方式。
 * @param payableAmount 最初报价应付总计，人民币元。
 * @param paymentDeadlineAt 首次创建时的现金付款截止时间，UTC，账期单为空。
 * @param termCode 首次创建时锁定的账期档位，现金单为空。
 */
public record OrderSubmissionReceipt(long orderId, String orderNo, long version, int pricingVersion,
                                     OrderSettlementMode settlementMode, BigDecimal payableAmount,
                                     LocalDateTime paymentDeadlineAt, String termCode) {}
