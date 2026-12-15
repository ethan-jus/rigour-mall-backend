package com.rigour.mall.trade.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单主单与当前报价的只读业务投影。
 *
 * @param id 订单行主键，用于授权范围内的结果归并和并发更新。
 * @param orderNo 稳定订单编号。
 * @param userNo 订单关联的会员编号。
 * @param clubCode 采购俱乐部业务编号，个人订单为空。
 * @param orderType PERSONAL 个人或 CLUB 俱乐部。
 * @param settlementMode 订单结算方式。
 * @param workflowStatus 交易内部流程节点，用于操作权限及时间线。
 * @param displayStatus 订单履约状态，未放行或取消时为空。
 * @param paymentStatus 现金实际支付或账期实际结清状态。
 * @param paymentStage 支付或放行分组，取消或关闭订单为空。
 * @param goodsAmount 赠品以外的商品原价总计，人民币元。
 * @param discountAmount 订单优惠金额，人民币元。
 * @param payableAmount 当前订单应付金额，人民币元。
 * @param discountRate 当前成交倍率，来自计价版本。
 * @param discountVersionSource 当前报价版本来源。
 * @param version 订单并发版本。
 * @param createdAt 下单时间，UTC。
 * @param paidAt 交易支付或放行时间，UTC。
 * @param completedAt 全部订单完成时间，UTC。
 * @param closedAt 订单关闭时间，UTC。
 * @param payExpireAt 现金支付截止时间，UTC。
 * @param buyerRemark 买家原始留言。
 * @param buyerPhoneSnapshot 下单手机号快照，历史无快照时为空。
 * @param freightAmount 下单时的运费（元），历史无记录时为空。
 * @param termCode 成交时冻结的账期档位编码。
 * @param creditDays 成交时冻结的账期自然日数。
 * @param provinceCode 下单收货地址快照省级编码，缺失时保留空。
 * @param cityCode 下单收货市级行政区划编码。
 * @param pricingVersion 当前业务报价版本号，历史缺失时为空。
 * @param cancelReason 订单取消或关闭原因。
 */
public record OrderHead(
        long id,
        String orderNo,
        String userNo,
        String clubCode,
        String orderType,
        OrderSettlementMode settlementMode,
        OrderWorkflowStatus workflowStatus,
        OrderFulfillmentStatus displayStatus,
        OrderPaymentStatus paymentStatus,
        OrderPaymentStage paymentStage,
        BigDecimal goodsAmount,
        BigDecimal discountAmount,
        BigDecimal payableAmount,
        BigDecimal discountRate,
        String discountVersionSource,
        long version,
        LocalDateTime createdAt,
        LocalDateTime paidAt,
        LocalDateTime completedAt,
        LocalDateTime closedAt,
        LocalDateTime payExpireAt,
        String buyerRemark,
        String cancelReason,
        String buyerPhoneSnapshot,
        BigDecimal freightAmount, String termCode, Integer creditDays, String provinceCode, String cityCode, Integer pricingVersion) {}
