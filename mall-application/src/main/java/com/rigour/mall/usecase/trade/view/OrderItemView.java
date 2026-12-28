package com.rigour.mall.usecase.trade.view;

import com.rigour.mall.trade.api.OrderItemStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/**
 * 订单成交商品或赠品。
 *
 * @param image 成交图片文件引用，缺少历史资料时为空。
 * @param productName 成交商品名称。
 * @param categoryName 成交品类名称，历史无快照时回查主档。
 * @param productCode 可追溯的商品编码。
 * @param skuCode 可追溯的规格编码。
 * @param skuSpec 成交规格描述，历史无快照时回查主档。
 * @param unitPrice 基础单位单价，人民币元。
 * @param quantity 订购基础件数。
 * @param saleUnitName 可追溯的基础销售单位。
 * @param discountRateBps 订单当前报价倍率，基点。
 * @param discountAmount 逐行优惠金额，无记录时为空。
 * @param subtotal 成交行应付金额，人民币元。
 * @param supplierNames 可追溯的供应商名称。
 * @param warehouseNames 本行实际配送仓，尚未发完或缺少配送关联时补充该商品或赠品的下单默认仓。
 * @param itemKind SALE 正常销售或 GIFT 赠品。
 * @param afterSaleStatus 关联售后状态，无法唯一确定时为空。
 * @param orderItemId 订单销售或赠品行内部 ID，以十进制字符串传输。
 * @param itemStatus 按实际签收和售后事实计算的商品状态。
 * @param afterSaleNo 唯一关联售后单或查询焦点的业务单号。
 * @param exchangedQty 本成交行有补发签收依据的换货基础件数。
 * @param returnedQty 本实购行累计核收退货基础件数，未核实时为空。
 * @param sale 实购或赠品成交单位快照，历史快照不全时为空。
 */
public record OrderItemView(
        @Schema(description = "成交图片文件引用，缺少历史资料时为空。") OrderFileReference image,
        @Schema(description = "成交商品名称。") String productName,
        @Schema(description = "成交品类名称，历史无快照时回查主档。") String categoryName,
        @Schema(description = "可追溯的商品编码。") String productCode,
        @Schema(description = "可追溯的规格编码。") String skuCode,
        @Schema(description = "成交规格描述，历史无快照时回查主档。") String skuSpec,
        @Schema(description = "基础单位单价，人民币元。") BigDecimal unitPrice,
        @Schema(description = "订购基础件数。") int quantity,
        @Schema(description = "可追溯的基础销售单位。") String saleUnitName,
        @Schema(description = "订单当前报价倍率，基点。") Integer discountRateBps,
        @Schema(description = "逐行优惠金额，无记录时为空。") BigDecimal discountAmount,
        @Schema(description = "成交行应付金额，人民币元。") BigDecimal subtotal,
        @Schema(description = "可追溯的供应商名称。") List<String> supplierNames,
        @Schema(description = "本行实际配送仓，尚未发完或缺少配送关联时补充该商品或赠品的下单默认仓。") List<String> warehouseNames,
        @Schema(description = "SALE 正常销售或 GIFT 赠品。") String itemKind,
        @Schema(description = "关联售后状态，无法唯一确定时为空。") String afterSaleStatus,
        @Schema(description = "订单销售或赠品行内部 ID，以十进制字符串传输。") String orderItemId,
        @Schema(description = "实购及赠品按各自来源行展示履约状态。未放行、取消、关闭或历史已完成订单缺少赠品签收依据时为空。", nullable = true) OrderItemStatus itemStatus,
        @Schema(description = "唯一关联售后单或查询焦点的业务单号。") String afterSaleNo,
        @Schema(description = "本实购行已完成实物核收的退货数量，按基础件计。无可核实数量时为空。") Integer returnedQty,
        @Schema(description = "按成交行累计补发已签收的换货基础件数，未核实为空。") Integer exchangedQty,
        @Schema(description = "实购或赠品成交单位快照，历史快照不全时为空。", implementation = Object.class,
                oneOf = {OrderSaleSnapshot.class, NullValue.class}) OrderSaleSnapshot sale) {

    // OpenAPI 3.1 的 null 是独立类型，不能和仅允许对象的引用同时约束同一字段。
    @Schema(types = {"null"})
    private record NullValue() {}

    public record OrderSaleSnapshot(
            @Schema(description = "下单选择的销售单位。", allowableValues = {"SINGLE", "CASE"}) String unit,
            @Schema(description = "销售单位的字典展示名，基础单位无法追溯时为空。", nullable = true) String unitName,
            @Schema(description = "按销售单位订购的数量。") int quantity,
            @Schema(description = "每销售单位成交单价，人民币元。") BigDecimal unitPrice,
            @Schema(description = "成交时每销售或赠送单位对应的基础件数。") int packQty) {}
}
