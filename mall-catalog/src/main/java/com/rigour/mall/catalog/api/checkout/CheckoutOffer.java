package com.rigour.mall.catalog.api.checkout;

import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import java.math.BigDecimal;

/**
 * 预结算与成交复核所使用的一条真实可售规格。
 *
 * @param listingId 在售记录内部主键，交易明细使用 offerId 关联。
 * @param offerId 当前小程序货架业务编号。
 * @param productId 商品主档内部主键。
 * @param productCode 商品主档业务编码。
 * @param skuId SKU 内部主键。
 * @param skuCode SKU 业务编码。
 * @param productName 当前商品主档名称。
 * @param skuSpec 当前 SKU 规格摘要。
 * @param categoryCode 商品所属品类编码。
 * @param categoryName 商品所属品类名称。
 * @param baseUnit 商品基础计量单位。
 * @param saleUnitMode 货架售卖单位模式，SINGLE 单个或 CASE 整箱。
 * @param packQty 一个货架售卖单位折合的基础件数，单个售卖为一。
 * @param casePackQty 货架标示的整箱件数。
 * @param skuSaleUom SKU 起订量对应的主档计量模式，PIECE 按件或 BOX 按箱。
 * @param skuPackQty SKU 主档定义的每箱基础件数。
 * @param minSaleQty SKU 主档配置的最小起订数量，按 SKU 主档计量模式解释。
 * @param baseUnitPrice SKU 基础售价，人民币元每基础计量单位。
 * @param catalogVersion 货架、SKU、主档及品类版本组成的公开目录版本。
 * @param parentCategoryCode 上级品类编码，无上级为空
 * @param rootCategoryCode 三级品类所属的一级品类编码，无祖级为空
 * @param coverFileKey 当前货架首图对象键，无图时为空。
 * @param supplierCode 仅用于批量获取成交时的供应商名称，不对会员展示。
 */
public record CheckoutOffer(
        long listingId, String offerId, long productId, String productCode, long skuId, String skuCode,
        String productName, String skuSpec, String categoryCode, String categoryName, String baseUnit,
        SaleUnitMode saleUnitMode, int packQty, int casePackQty, String skuSaleUom, int skuPackQty,
        int minSaleQty, BigDecimal baseUnitPrice, String catalogVersion, String coverFileKey,
        String parentCategoryCode, String rootCategoryCode, String supplierCode) {}
