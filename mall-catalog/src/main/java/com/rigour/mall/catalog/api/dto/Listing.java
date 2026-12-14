package com.rigour.mall.catalog.api.dto;

import com.rigour.mall.catalog.api.enums.ListingAction;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 后台用于列表及详情展示的在售商品货架。
 *
 * @param saleProductNo 渠道货架的唯一业务编号，用于详情、编辑、状态变更及图片关联。
 * @param productCode 绑定的商品主档业务编码，对应商品库 SPU 编码。
 * @param skuCode 绑定的商品规格业务编码，对应商品库 SKU 编码。
 * @param productName 当前商品主档名称。
 * @param categoryCode 当前商品主档所属品类的业务编码。
 * @param categoryName 当前商品主档所属品类的名称。
 * @param spec 商品库维护的 SKU 规格展示摘要，例如颜色或尺寸。
 * @param baseUnit 来自商品主档的基础计量单位，例如件。
 * @param baseSalePrice 当前 SKU 每个基础单位的标价，单位为人民币元。
 * @param saleUnitMode 货架当前按单个或整箱售卖的配置。
 * @param boxQty 一个售卖单位包含的基础件数。按单个销售时为 1。
 * @param casePackQty 货架配置的实际整箱基础件数，按单个销售时也保留。
 * @param defaultPackQty SKU 主档当前提供的默认整箱件数。
 * @param minSaleQty 商品库 SKU 配置的最小起订数量，沿用 SKU 的计量口径。
 * @param status 该货架当前的发布状态。
 * @param description 货架编辑维护的商品描述。
 * @param coverImage 货架的首张展示图。缺少有效图集时返回空值。
 * @param images 货架当前有效的有序图集，无图时返回空列表。
 * @param version 当前货架乐观锁版本，对应库表的 revision，写操作用其校验并发。
 * @param firstPublishedAt 首次成功发布时间，UTC 时间，未发布时为空。
 * @param publishedAt 最近一次成功发布时间，UTC 时间，未发布时为空。
 * @param offShelfAt 最近一次停售时间，UTC 时间，无相应记录时为空。
 * @param allowedActions 由当前员工权限与货架状态计算的可操作项。
 */
public record Listing(
        String saleProductNo, String productCode, String skuCode, String productName, String categoryCode,
        String categoryName, String spec, String baseUnit, BigDecimal baseSalePrice,
        SaleUnitMode saleUnitMode, int boxQty, int casePackQty, int defaultPackQty, int minSaleQty, ListingStatus status, String description,
        Image coverImage, List<Image> images, long version, Instant firstPublishedAt,
        Instant publishedAt, Instant offShelfAt, List<ListingAction> allowedActions) {}
