package com.rigour.mall.catalog.internal.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.catalog.internal.CatalogBusinessCode;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * MyBatis-Plus 新增货架时使用的持久化实体。
 *
 * @param id 货架内部主键，由应用生成的雪花 ID。
 * @param saleProductNo 稳定的货架业务编号，供图集关联与 HTTP 定位。
 * @param channelCode 该货架归属的销售渠道编码，当前接入微信小程序渠道。
 * @param productCode 货架关联的商品主档编码，对应 catalog_spu.code。
 * @param skuCode 货架关联的规格编码，对应 catalog_sku.sku_code，在同渠道有效货架中唯一。
 * @param displayTitle 新建时从商品主档读取的标题兼容值。
 * @param salePrice 新建时从 SKU 读取的基础单位售价兼容值，单位为人民币元。
 * @param status 新货架生命周期的初始状态，可为待发布或在售。
 * @param saleUnitMode 货架按单个或整箱销售的配置。
 * @param boxQty 一个售卖单位所含基础件数，按单个销售时为 1。
 * @param casePackQty 货架设置的一个整箱所含的基础件数。
 * @param description 运营为小程序公开详情维护的商品描述。
 * @param firstPublishedAt 首次成功发布时间，UTC 时间。新增待发布记录时为空。
 * @param publishedAt 最近一次成功发布时间，UTC 时间。新增即发布时与首次发布时间相同。
 * @param createdBy 执行新增操作的员工 ID，用于货架审计。
 * @param updatedBy 本次写入的更新人员工 ID，新建时与创建人相同。
 */
@TableName("catalog_listing")
public record ListingInsert(
        @TableId(type = IdType.INPUT) Long id,
        String saleProductNo,
        String channelCode,
        String productCode,
        String skuCode,
        String displayTitle,
        BigDecimal salePrice,
        ListingStatus status,
        SaleUnitMode saleUnitMode,
        int boxQty,
        int casePackQty,
        String description,
        LocalDateTime firstPublishedAt,
        LocalDateTime publishedAt,
        long createdBy,
        long updatedBy) {
    public ListingInsert {
        if (id == null || id <= 0 || channelCode == null || channelCode.isBlank()
                || productCode == null || productCode.isBlank() || skuCode == null || skuCode.isBlank()) {
            throw new IllegalArgumentException("新增在售商品须有正数主键、销售渠道、商品编码与 SKU 编码");
        }
        CatalogBusinessCode.requireNewListing(id, saleProductNo);
    }
}
