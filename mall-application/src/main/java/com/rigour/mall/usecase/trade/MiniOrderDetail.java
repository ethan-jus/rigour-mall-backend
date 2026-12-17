package com.rigour.mall.usecase.trade;

import com.rigour.mall.trade.api.OrderAddress;
import com.rigour.mall.trade.api.OrderItemStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 订单详情。商品停售后仍使用成交快照，重新购买需用在售编号重新询价。
 * @param order 订单摘要。
 * @param goodsAmount 折前商品金额，元。
 * @param discountAmount 成交优惠，元。
 * @param freightAmount 运费，元。
 * @param address 收货地址快照，手机号脱敏，代查门店订单时省略。
 * @param items 实购及赠品明细。
 * @param logistics 物流单和签收时间。
 * @param financeConfirmed 已全额核销。
 * @param invoiceRequestNo 本人的有效发票申请号，门店代查不返回。
 * @param canApplyInvoice 当前满足申请条件，提交时仍以财务复核为准。
 * @param canCancel 本人无支付尝试的待支付现金单可取消。
 * @param canRemind 本人尚未全部出库的已放行订单可催发货。
 */
public record MiniOrderDetail(MiniOrderSummary order, BigDecimal goodsAmount, BigDecimal discountAmount,
        BigDecimal freightAmount, OrderAddress address, List<Item> items, List<Shipment> logistics,
        boolean financeConfirmed, String invoiceRequestNo, boolean canApplyInvoice, boolean canCancel, boolean canRemind) {
    /**
     * @param itemId 成交行标识，没有独立业务编号，按行类型区分实购和赠品。
     * @param itemKind SALE 实购，GIFT 赠品。
     * @param offerId 在售编号，可用于重新询价。
     * @param skuCode 规格编码。
     * @param productName 成交商品名称。
     * @param skuSpec 成交规格说明。
     * @param imageUrl 成交首图公桶地址。
     * @param saleUnit 购买单位。
     * @param saleQuantity 按购买单位计量的数量。
     * @param saleUnitPrice 购买单位单价，元。
     * @param quantity 基础件数。
     * @param shippedQty 已出库件数。
     * @param acceptedQty 已签收件数。
     * @param subtotal 成交行金额，元。
     * @param itemStatus 实购及赠品按各自来源行展示履约状态。未放行、取消、关闭或历史已完成订单缺少赠品签收依据时为空。
     * @param warehouseCode 下单时分配的发货仓编号。
     */
    public record Item(String itemId, String itemKind, String offerId, String skuCode, String productName,
            String skuSpec, String imageUrl, String saleUnit, Integer saleQuantity, BigDecimal saleUnitPrice,
            int quantity, int shippedQty, int acceptedQty, BigDecimal subtotal, OrderItemStatus itemStatus,
            String warehouseCode) {}

    /**
     * @param shipmentNo 发货单号。
     * @param warehouseName 发货仓名称。
     * @param deliveryMode 配送方式。
     * @param carrierName 承运商名称。
     * @param trackingNo 物流运单号。
     * @param status 仓配单状态。
     * @param shippedAt 出库时间。
     * @param acceptedAt 已登记的签收时间。
     */
    @Schema(name = "MiniOrderShipment", description = "会员可见的销售订单发货与签收记录。")
    public record Shipment(String shipmentNo, String warehouseName, String deliveryMode, String carrierName,
            String trackingNo, String status, Instant shippedAt, Instant acceptedAt) {}
}
