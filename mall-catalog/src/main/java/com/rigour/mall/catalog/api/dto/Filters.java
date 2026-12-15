package com.rigour.mall.catalog.api.dto;

import com.rigour.mall.catalog.api.enums.ListingStatus;

/**
 * 后台货架列表的分页和筛选条件。
 *
 * @param productName 商品主档名称的模糊匹配词，空值时忽略该条件。
 * @param categoryCode 需匹配的品类业务编码，空值时查询各品类。
 * @param status 需匹配的货架状态，空值时查询各状态。
 * @param supplierCode 商品默认供应商业务编号，空值时查询全部供应商。
 * @param supplierMissing 指定的供应商不存在或已删除时，返回空页并保留渠道统计。
 * @param page 从 1 开始的页码。
 * @param size 每页最多返回的条数，允许 1 至 100。
 */
public record Filters(String productName, String categoryCode, ListingStatus status, String supplierCode,
                      boolean supplierMissing, int page, int size) {
    /** 适用于不筛选供应商或已校验供应商的调用。 */
    public Filters(String productName, String categoryCode, ListingStatus status, String supplierCode, int page, int size) {
        this(productName, categoryCode, status, supplierCode, false, page, size);
    }
}
