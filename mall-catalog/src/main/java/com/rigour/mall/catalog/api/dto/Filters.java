package com.rigour.mall.catalog.api.dto;

import com.rigour.mall.catalog.api.enums.ListingStatus;

/**
 * 后台货架列表的分页和筛选条件。
 *
 * @param productName 商品主档名称的模糊匹配词，空值时忽略该条件。
 * @param categoryCode 需匹配的品类业务编码，空值时查询各品类。
 * @param status 需匹配的货架状态，空值时查询各状态。
 * @param supplierCode 商品默认供应商编号，用于匹配已保存编号的主档。
 * @param supplierId 由应用层按供应商编码解析的默认供应商主键，空值时查询全部供应商。
 * @param page 从 1 开始的页码。
 * @param size 每页最多返回的条数，允许 1 至 100。
 */
public record Filters(String productName, String categoryCode, ListingStatus status, String supplierCode,
                      Long supplierId, int page, int size) {
    /** 保留未指定业务编号的历史筛选调用。 */
    public Filters(String productName, String categoryCode, ListingStatus status, Long supplierId, int page, int size) {
        this(productName, categoryCode, status, null, supplierId, page, size);
    }
}
