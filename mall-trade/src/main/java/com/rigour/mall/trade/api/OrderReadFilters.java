package com.rigour.mall.trade.api;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 已校验的订单列表条件。UTC 时间范围左闭右开。
 *
 * @param keyword 匹配订单编号的原始关键字。
 * @param userNos 用户域中匹配关键字的会员编号。
 * @param clubCodes 客户域中匹配关键字的俱乐部编号。
 * @param settlementMode 按结算方式查找。
 * @param displayStatus 按展示状态查找。
 * @param paymentStatus 实际支付状态，独立于账期授权。
 * @param collectionGroup 账期应收分组。
 * @param paymentStage 按支付或授权分组查找。
 * @param from 开始下单时间，UTC。
 * @param until 结束下单时间，UTC，不包含端点。
 */
public record OrderReadFilters(
        String keyword,
        List<String> userNos,
        List<String> clubCodes,
        OrderSettlementMode settlementMode,
        OrderFulfillmentStatus displayStatus,
        OrderPaymentStatus paymentStatus,
        OrderCollectionGroup collectionGroup,
        OrderPaymentStage paymentStage,
        LocalDateTime from,
        LocalDateTime until) {}
