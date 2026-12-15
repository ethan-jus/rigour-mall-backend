package com.rigour.mall.trade.api;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 已校验的订单列表条件。UTC 时间范围左闭右开。
 *
 * @param keyword 匹配订单编号的原始关键字。
 * @param userNos 用户域中匹配关键字的会员编号。
 * @param legacyBuyerIds 仅用于未保存会员编号的历史订单的买家 ID。
 * @param clubCodes 客户域中匹配关键字的俱乐部编号。
 * @param legacyClubIds 仅用于未保存俱乐部编号的历史订单的俱乐部 ID。
 * @param settlementMode 按结算方式查找。
 * @param displayStatus 按展示状态查找。
 * @param paymentStage 按支付或授权分组查找。
 * @param from 开始下单时间，UTC。
 * @param until 结束下单时间，UTC，不包含端点。
 */
public record OrderReadFilters(
        String keyword,
        List<String> userNos,
        List<Long> legacyBuyerIds,
        List<String> clubCodes,
        List<Long> legacyClubIds,
        OrderSettlementMode settlementMode,
        OrderDisplayStatus displayStatus,
        OrderPaymentStage paymentStage,
        LocalDateTime from,
        LocalDateTime until) {}
