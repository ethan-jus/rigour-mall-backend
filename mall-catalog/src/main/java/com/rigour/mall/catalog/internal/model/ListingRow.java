package com.rigour.mall.catalog.internal.model;

import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 货架、所属主档和规格联查的数据库投影。
 *
 * @param id 货架表内部主键，用于更新条件与历史关系。
 * @param saleProductNo 货架业务编号，用于唯一查询及图集关联。
 * @param productCode 由 catalog_spu.code 对应的商品主档业务编码。
 * @param skuCode 由 catalog_sku.sku_code 对应的商品规格业务编码。
 * @param productName 当前商品主档名称，来自 catalog_spu.name。
 * @param categoryCode 关联品类的业务编码，来自 catalog_category.code。
 * @param categoryName 关联品类的名称，来自 catalog_category.name。
 * @param spec 当前 SKU 的规格摘要，来自 catalog_sku.spec_summary。
 * @param baseUnit 商品的基本计量单位，来自 catalog_spu.unit_name。
 * @param baseSalePrice SKU 每基础单位的当前售价，来自 catalog_sku.base_price，单位为人民币元。
 * @param saleUnitMode 货架的单个或整箱销售配置。
 * @param boxQty 一个售卖单位的基础件数。
 * @param casePackQty 来自货架的整箱基础件数，兼容旧写入时取商品库默认值。
 * @param defaultPackQty SKU 商品主档的默认整箱件数。
 * @param minSaleQty SKU 最小起订数量，来自 catalog_sku.min_sale_qty。
 * @param status 来自 catalog_listing.status 的当前货架状态。
 * @param description 来自货架表的当前商品描述。
 * @param version 来自 catalog_listing.revision 的货架乐观锁版本。
 * @param skuVersion SKU 当前版本，用于生成目录版本。
 * @param spuVersion 商品主档当前版本，用于生成目录版本。
 * @param categoryVersion 所属品类当前版本，用于生成目录版本。
 * @param firstPublishedAt 首次成功发布时间，UTC 时间，可为空。
 * @param publishedAt 最近一次成功发布时间，UTC 时间，可为空。
 * @param offShelfAt 最近一次停售时间，UTC 时间，无记录时为空。
 * @param updatedAt 货架最近更新时间，来自 catalog_listing.updated_time，按 UTC 存储。
 */
public record ListingRow(
        long id, String saleProductNo, String productCode, String skuCode, String productName,
        String categoryCode, String categoryName, String spec, String baseUnit, BigDecimal baseSalePrice,
        SaleUnitMode saleUnitMode, int boxQty, int casePackQty, int defaultPackQty, int minSaleQty, ListingStatus status, String description,
        long version,
        long skuVersion, long spuVersion, long categoryVersion, LocalDateTime firstPublishedAt,
        LocalDateTime publishedAt, LocalDateTime offShelfAt, LocalDateTime updatedAt) {}
