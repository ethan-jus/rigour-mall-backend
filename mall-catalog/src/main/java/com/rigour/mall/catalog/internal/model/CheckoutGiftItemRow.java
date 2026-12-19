package com.rigour.mall.catalog.internal.model;

import com.rigour.mall.catalog.api.checkout.CheckoutPromotionItem;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;

/**
 * 商品主档核验通过的促销明细行。
 *
 * @param ruleNo 规则业务编号。
 * @param itemRole CONDITION 门槛商品或 GIFT 赠品。
 * @param skuId SKU 内部主键。
 * @param skuCode SKU 业务编码。
 * @param productId 商品主档内部主键。
 * @param productCode 商品主档业务编码。
 * @param productName 商品主档名称。
 * @param skuSpec SKU 规格摘要。
 * @param baseUnit 商品基础单位。
 * @param quantity 规则配置的数量。
 * @param unitMode 规则使用的单位模式。
 * @param packQty 该规则单位换算的基础件数。
 * @param categoryCode 商品品类编码
 * @param parentCategoryCode 上级品类编码，无上级为空
 * @param rootCategoryCode 三级品类所属的一级品类编码，无祖级为空
 * @param skuVersion SKU 主档版本。
 * @param categoryName 成交时的品类名称。
 * @param supplierCode 仅用于批量获取成交时的供应商名称，不对会员展示。
 */
public record CheckoutGiftItemRow(
        String ruleNo, String itemRole, long skuId, String skuCode, long productId, String productCode,
        String productName, String skuSpec, String baseUnit, int quantity, SaleUnitMode unitMode,
        int packQty, long skuVersion, String categoryCode, String parentCategoryCode, String rootCategoryCode,
        String categoryName, String supplierCode) {
    /** 返回下单所需的促销商品事实。 */
    public CheckoutPromotionItem item() {
        return new CheckoutPromotionItem(skuId, skuCode, productId, productCode, productName, skuSpec,
                baseUnit, quantity, unitMode, packQty, skuVersion, categoryCode, parentCategoryCode, rootCategoryCode,
                categoryName, supplierCode);
    }
}
