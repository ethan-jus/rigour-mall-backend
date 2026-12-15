package com.rigour.mall.trade.internal.model;

import com.rigour.mall.trade.api.OrderSettlementMode;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 幂等重放只读投影，金额与时限来自首次建单快照。
 *
 * @param requestHash 原始规范化请求摘要。
 * @param clubCode 首次成交锁定的采购俱乐部编号，个人单为空。
 * @param orderId 原订单内部主键。
 * @param orderNo 原订单业务编号。
 * @param pricingVersion 初始报价版本序号。
 * @param settlementMode 原结算方式。
 * @param payableAmount 初始报价应付金额，人民币元。
 * @param paymentDeadlineAt 初始付款截止时间，UTC。
 * @param termCode 首次建单冻结的账期档位编码。
 */
public record CheckoutOrderReplayRow(String requestHash, String clubCode, long orderId, String orderNo, int pricingVersion,
                                     OrderSettlementMode settlementMode, BigDecimal payableAmount,
                                     LocalDateTime paymentDeadlineAt, String termCode) {}
