package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.catalog.api.dto.Image;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/** 购物车按当前目录估价。收货地区、支付方式、赠品和最终应付以预结算为准。 */
public record CartView(
        @Schema(description = "采购俱乐部 ID，个人采购为空。") String clubId,
        @Schema(description = "当前主体整车采购意向版本，含失效及未勾选行。清空时必须原样传回，避免误删后来变更的商品。",
                pattern = "^[0-9a-f]{64}$") String cartRevision,
        @Schema(description = "采购明细，含可移除的已失效商品。") List<CartItem> items,
        @Schema(description = "有效商品销售单位总数。") long totalQuantity,
        @Schema(description = "已勾选的有效商品销售单位总数。") long selectedQuantity,
        @Schema(description = "已选商品折前总价（元）。") BigDecimal goodsAmount,
        @Schema(description = "预估现金优惠（元），基础现金折扣与俱乐部等级折扣择优，不叠加。") BigDecimal discountAmount,
        @Schema(description = "预估现金应付（元），不含运费。") BigDecimal payableAmount,
        @Schema(description = "预估现金折扣系数，1 表示无优惠。") BigDecimal discountRate,
        @Schema(description = "按已勾选商品计算公开买赠门槛、进度与差额，实际选择在预结算时确认。") List<PromotionChoice> promotionOptions,
        @Schema(description = "勾选合计超出金额范围或现金折后不足一分时的提示。未勾选或金额正常时为空，最终以预结算为准。")
        String cashEstimateWarning) {

    /** 可售时以在售编号、SKU 编码和销售单位数提交预结算，失效行不计价。 */
    public record CartItem(
            @Schema(description = "购物车明细 ID。") String itemId,
            @Schema(description = "当前行版本，修改和删除时原样传回。") String version,
            @Schema(description = "是否勾选。") boolean selected,
            @Schema(description = "当前能否按所选数量结算。") boolean available,
            @Schema(description = "失效或数量不符原因，可用时为空。") String unavailableReason,
            @Schema(description = "在售商品编号。") String offerId,
            @Schema(description = "规格编码。") String skuCode,
            @Schema(description = "商品名称。") String productName,
            @Schema(description = "规格摘要。") String skuSpec,
            @Schema(description = "品类名称。") String categoryName,
            @Schema(description = "公桶首图，无图时为空。") Image image,
            @Schema(description = "销售单位名称。") String saleUnitName,
            @Schema(description = "销售单位数，规格变化导致无法折算时为空。") Integer quantity,
            @Schema(description = "每销售单位包含的基础件数。") Integer packQty,
            @Schema(description = "按当前销售单位折算的最小起订数量。") Long minOrderQuantity,
            @Schema(description = "购买基础件数，按此数量与成交扣减对账。") int baseUnitQuantity,
            @Schema(description = "当前目录每销售单位原价（元）。") BigDecimal unitPrice,
            @Schema(description = "当前行折前小计（元）。") BigDecimal lineAmount,
            @Schema(description = "有效行预估现金折后单价（元），仅供展示，四舍五入至分，不能乘数量反推行应付。失效行为空。") BigDecimal cashUnitPrice,
            @Schema(description = "勾选有效行预估现金应付（元），与现金预结算同按在售编号升序累计舍入后取差。未选或失效为空。")
            BigDecimal cashLineAmount) {}
}
