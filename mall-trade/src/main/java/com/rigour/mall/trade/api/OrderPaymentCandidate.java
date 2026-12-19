package com.rigour.mall.trade.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 支付筛选使用的订单事实，避免分批核验时加载整张订单及关联资料。
 *
 * @param id 批次内结果归并主键和同时间游标。
 * @param orderNo 与业务应收和支付交易关联的唯一订单编号。
 * @param settlementMode 现金支付或账期支付。
 * @param payableAmount 订单应付金额，单位为人民币元。
 * @param paymentStage 支付或授权放行阶段，取消或关闭时为空。
 * @param paidAt 现金实付或账期放行时间，UTC。
 * @param createdAt 下单时间，UTC，作为分页游标。
 * @param closedAt 本单取消或关闭时刻，UTC。
 * @param payExpireAt 付款截止时刻，UTC。
 * @param pricingVersion 当前报价版本，历史无版本时为空。
 */
public record OrderPaymentCandidate(long id, String orderNo, OrderSettlementMode settlementMode,
                                    BigDecimal payableAmount, OrderPaymentStage paymentStage,
                                    LocalDateTime paidAt, LocalDateTime createdAt, LocalDateTime closedAt,
                                    LocalDateTime payExpireAt, Integer pricingVersion) {}
