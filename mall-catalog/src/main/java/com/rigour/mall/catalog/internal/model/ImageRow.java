package com.rigour.mall.catalog.internal.model;

/**
 * 货架图片的 MyBatis 读写映射。
 *
 * @param id 图片行主键，由应用生成的雪花 ID。
 * @param listingId 兼容历史链路的货架主键，对应 catalog_listing.id。
 * @param saleProductNo 归属货架的业务编号，对应 catalog_listing.sale_product_no。
 * @param fileKey 对象存储图片键，对应 catalog_listing_image.file_key。
 * @param sortOrder 图片在该货架图集内的展示次序，从 0 开始。
 * @param cover 该图片是否标记为图集封面。
 * @param staffId 维护图片的员工 ID。查询时取创建人，历史无来源记录时可为空。
 */
public record ImageRow(long id, long listingId, String saleProductNo, String fileKey, int sortOrder, boolean cover,
                Long staffId) {}
