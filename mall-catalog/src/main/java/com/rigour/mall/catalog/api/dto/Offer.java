package com.rigour.mall.catalog.api.dto;

import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import java.math.BigDecimal;

/**
 * 小程序商品可供选购的售卖规格。
 *
 * @param offerId 当前唯一售卖规格标识，取该规格所在的货架业务编号。
 * @param skuCode 规格对应的商品库 SKU 业务编码。
 * @param spec 商品库维护的 SKU 规格展示摘要。
 * @param baseUnit 商品的基础计量单位，例如件。
 * @param saleUnitMode 客户端选择的一次购买单位为单个或整箱。
 * @param packQty 一个售卖单位折合的基础件数。按单个销售时为 1。
 * @param minSaleQty 商品库 SKU 配置的最小起订数量，沿用 SKU 的计量口径。
 * @param listPrice 一个售卖单位的标价，单位为人民币元，按基础单价乘换算件数计算。
 * @param catalogVersion 由货架、SKU、主档及品类版本组成的公开目录版本。
 * @param buyable 该规格是否通过当前货架及主档的公开可购检查。
 */
public record Offer(
        String offerId, String skuCode, String spec, String baseUnit, SaleUnitMode saleUnitMode, int packQty,
        int minSaleQty, BigDecimal listPrice, String catalogVersion, boolean buyable) {}
