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
 * @param discountRate 当前成交版本的折扣系数，1 表示原价。
 * @param buyerNote 本人的下单留言，门店代查返回空。
 * @param freightAmount 运费，元。
 * @param address 收货地址快照，手机号脱敏，代查门店订单时省略。
 * @param items 实购及赠品明细。
 * @param logistics 物流单和签收时间。
 * @param financeConfirmed 已全额核销。
 * @param invoiceRequestNo 本人的有效发票申请号，门店代查不返回。
 * @param canApplyInvoice 当前满足申请条件，提交时仍以财务复核为准。
 * @param availableInvoiceAmount 本人当前可开净额，无资格为零，门店代查为空。
 * @param invoiceBlockReason 不能开票的具体原因，可开票或门店代查时为空。
 * @param canCancel 本人尚未发起支付或已核销可整单停发的现金单可取消。
 * @param canRemind 本人尚未全部出库的已放行订单可催发货。
 * @param refundStatus 原路退款状态，未记录时为空。与原付款及履约状态独立。
 * @param refundingAmount 在途退款合计，元。
 * @param refundedAmount 成功退款合计，元。不含应收冲减。
 */
public record MiniOrderDetail(MiniOrderSummary order, BigDecimal goodsAmount, BigDecimal discountAmount,
        BigDecimal freightAmount,
        @Schema(description = "本单成交版本的折扣系数，0.8 表示 8 折。历史未记录时为空。") BigDecimal discountRate,
        @Schema(description = "下单人自己的买家留言，代查不返回。") String buyerNote,
        OrderAddress address, List<Item> items, List<Shipment> logistics,
        boolean financeConfirmed, String invoiceRequestNo, boolean canApplyInvoice,
        @Schema(description = "本人当前可开票净额，元，门店代查不返回") BigDecimal availableInvoiceAmount,
        @Schema(description = "开票拦截原因，仅本人不可开票时返回") String invoiceBlockReason,
        boolean canCancel, boolean canRemind,
        @Schema(description = "原路退款进度，未发生时为空", allowableValues = {"PENDING", "FAILED", "PARTIAL", "REFUNDED"}) String refundStatus,
        @Schema(description = "在途退款金额，元") BigDecimal refundingAmount,
        @Schema(description = "累计已退金额，元，不含应收冲减") BigDecimal refundedAmount) {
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
     * @param packQty 每个成交或赠送单位的基础件数。
     * @param baseUnit 成交时的基础计量单位。
     * @param categoryName 成交时的品类名称。
     */
    public record Item(String itemId, String itemKind, String offerId, String skuCode, String productName,
            String skuSpec, String imageUrl, String saleUnit, Integer saleQuantity, BigDecimal saleUnitPrice,
            int quantity, int shippedQty, int acceptedQty, BigDecimal subtotal, OrderItemStatus itemStatus,
            String warehouseCode, Integer packQty, String baseUnit, String categoryName) {}

    /**
     * @param shipmentNo 发货单号。
     * @param warehouseName 发货仓名称。
     * @param deliveryMode 配送方式。
     * @param carrierName 承运商名称。
     * @param trackingNo 物流运单号。
     * @param status 仓配单状态。
     * @param shippedAt 出库时间。
     * @param acceptedAt 已登记的有效签收时间。拒收或短收也不能重复签收。
     * @param canAccept 本人能否逐行确认本批实际收货。
     * @param lines 本批待确认的实发来源行，不可签时为空数组。
     */
    @Schema(name = "MiniOrderShipment", description = "会员可见的销售订单发货与签收记录。")
    public record Shipment(String shipmentNo, String warehouseName, String deliveryMode, String carrierName,
            String trackingNo, String status, Instant shippedAt, Instant acceptedAt,
            boolean canAccept, List<ShipmentLine> lines) {}

    /** 实购和赠品分别按来源行展示。件数为本批实发数量，不作为默认实签值。 */
    @Schema(name = "MiniOrderShipmentLine")
    public record ShipmentLine(String itemKind, String itemId, int shippedQty) {}
}
