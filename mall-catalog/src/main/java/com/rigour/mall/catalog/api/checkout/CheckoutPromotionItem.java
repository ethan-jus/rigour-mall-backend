package com.rigour.mall.catalog.api.checkout;

import com.rigour.mall.catalog.api.enums.SaleUnitMode;

/**
 * 促销规则保存的商品单位和当前主档规格。
 *
 * @param skuId SKU 内部主键。
 * @param skuCode SKU 业务编码。
 * @param productId 商品主档内部主键。
 * @param productCode 商品主档业务编码。
 * @param productName 当前商品主档名称。
 * @param skuSpec 当前 SKU 规格摘要。
 * @param baseUnit 商品基础计量单位。
 * @param quantity 门槛或赠品数量，按促销规则配置时选择的单位计算。
 * @param unitMode 规则计量模式，SINGLE 单个或 CASE 整箱。
 * @param packQty 本次预结算的每单位基础件数，整箱优先使用当前在售箱规。
 * @param categoryCode 商品品类编码
 * @param parentCategoryCode 上级品类编码，无上级为空
 * @param rootCategoryCode 三级品类所属的一级品类编码，无祖级为空
 * @param skuVersion 当前 SKU 主档版本。
 * @param categoryName 成交时的品类名称。
 * @param supplierCode 仅用于批量获取成交时的供应商名称，不对会员展示。
 */
public record CheckoutPromotionItem(
        long skuId, String skuCode, long productId, String productCode, String productName, String skuSpec,
        String baseUnit, int quantity, SaleUnitMode unitMode, int packQty, long skuVersion, String categoryCode, String parentCategoryCode, String rootCategoryCode,
        String categoryName, String supplierCode) {}
