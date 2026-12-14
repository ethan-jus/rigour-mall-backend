package com.rigour.mall.web.admin.catalog.dto;

import com.rigour.mall.usecase.catalog.ListingSupplierOption;
import java.util.List;

/**
 * 后台在售商品供应商筛选数据。
 *
 * @param items 未删除的供应商选项，按名称和主键排序。
 */
public record ListingSupplierOptions(List<ListingSupplierOption> items) {}
