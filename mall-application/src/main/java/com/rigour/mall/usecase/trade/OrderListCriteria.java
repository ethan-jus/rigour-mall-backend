package com.rigour.mall.usecase.trade;

import com.rigour.mall.trade.api.OrderCollectionGroup;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.time.LocalDate;

/**
 * 后台订单列表的搜索条件。
 *
 * @param keyword 按订单编号、俱乐部名称或下单用户名称查找。
 * @param settlementMode 交易结算方式。
 * @param displayStatus 订单展示状态。
 * @param paymentStatus 订单实际支付状态。
 * @param orderDate 按北京时间的下单日期。
 * @param paymentStage 现金支付或账期授权分组。
 * @param collectionGroup 账期订单的应收分组。
 * @param afterSalePendingReview 只看待审核售后对应的订单。
 * @param page 从 1 开始的页码。
 * @param size 每页 1 至 100 条。
 */
public record OrderListCriteria(
        String keyword, OrderSettlementMode settlementMode, OrderFulfillmentStatus displayStatus,
        OrderPaymentStatus paymentStatus, LocalDate orderDate, OrderPaymentStage paymentStage,
        OrderCollectionGroup collectionGroup, boolean afterSalePendingReview, int page, int size) {}
