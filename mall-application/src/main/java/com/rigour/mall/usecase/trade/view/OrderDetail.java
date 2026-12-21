package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 后台订单详情。
 *
 * @param order 订单概要。
 * @param salesDiscount 折扣能力。
 * @param statusNodes 交易及服务状态节点。
 * @param buyerAndShipping 下单人及收货快照。
 * @param items 成交商品及赠品。
 * @param amounts 成交和财务金额。
 * @param logistics 有事实支撑的配送和签收。
 * @param fulfillment 仓库实时履约进度，未接入或返回异常时为空。
 * @param payment 支付和退款事实。
 * @param invoice 发票状态及开具时间。
 * @param afterSales 该订单售后摘要。
 * @param logs 已写入的状态流转日志。
 * @param giftReviews 仅有售后查看权限时提供的赠品实物核对结果。
 * @param afterSaleItems 售后登记入口尚未接入时为空。
 * @param contractFile 本订单授权读取的已签合同。
 * @param receivable 该订单关联的真实财务应收，无应收时为空。
 */
public record OrderDetail(
        @Schema(description = "订单概要。") OrderOverview order,
        @Schema(description = "折扣能力。") OrderDiscountInfo salesDiscount,
        @Schema(description = "交易及服务状态节点。") OrderStatusNodes statusNodes,
        @Schema(description = "下单人及收货快照。") OrderParty buyerAndShipping,
        @Schema(description = "成交商品及赠品。") List<OrderItemView> items,
        @Schema(description = "成交和财务金额。") OrderAmounts amounts,
        @Schema(description = "有事实支撑的配送和签收。") OrderLogistics logistics,
        @Schema(description = "仓库实时履约进度，未接入或返回异常时为空。", nullable = true) OrderFulfillmentView fulfillment,
        @Schema(description = "支付和退款事实。") OrderPayment payment,
        @Schema(description = "发票状态及开具时间。") OrderInvoice invoice,
        @Schema(description = "该订单售后摘要。") List<OrderAfterSale> afterSales,
        @Schema(description = "已写入的状态流转日志。") List<OrderTimelineNode> logs,
        @Schema(description = "按原赠品行独立重建实物核对记录，仅授权售后可见。") List<GiftReview> giftReviews,
        @Schema(description = "售后登记入口尚未接入时为空。") List<String> afterSaleItems,
        @Schema(description = "本订单授权读取的已签合同。") OrderFileReference contractFile,
        @Schema(description = "该订单关联的真实财务应收，无记录时为空。") OrderReceivableView receivable) {
    @Schema(name = "OrderGiftReview")
    public record GiftReview(
            @Schema(description = "成交赠品规格编码。") String skuCode,
            @Schema(description = "赠品名称快照。") String productName,
            @Schema(description = "尚待回收基础件数，依据不足时为空。不影响实购退款。") Integer toRecover,
            @Schema(description = "已核对的退回基础件数，依据不足时为空。") Integer recovered) {}
}
