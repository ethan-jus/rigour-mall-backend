package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.catalog.api.dto.Image;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/** 确认页售卖行，金额均为人民币元，保留两位小数。 */
public record QuotedItem(
        @Schema(description = "可购买规格标识。")
        String offerId,
        @Schema(description = "在售商品业务编号。")
        String saleProductNo,
        @Schema(description = "成交规格编码。")
        String skuCode,
        @Schema(description = "购买商品名称。")
        String productName,
        @Schema(description = "购买规格说明。")
        String skuSpec,
        @Schema(description = "商品品类名称。")
        String categoryName,
        @Schema(description = "首图对象键与公开地址，无图片时为空。")
        Image image,
        @Schema(description = "售卖单位名称。")
        String saleUnitName,
        @Schema(description = "本次购买的售卖单位数量。")
        int quantity,
        @Schema(description = "每售卖单位的基础件数。")
        int packQty,
        @Schema(description = "下单基础件数。")
        int baseUnitQuantity,
        @Schema(description = "一个售卖单位的原价（元）。")
        BigDecimal unitPrice,
        @Schema(description = "本行优惠分摊（元）。")
        BigDecimal lineDiscountAmount,
        @Schema(description = "本行实际应付（元）。")
        BigDecimal linePayableAmount,
        @Schema(description = "确认时的在售目录版本。")
        String catalogVersion,
        @Schema(description = "本行默认发货仓编码，提交时重新选仓。暂无可用总部仓时可能为空，不阻止下单。", nullable = true)
        String defaultWarehouseCode) {}
