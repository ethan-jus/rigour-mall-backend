package com.rigour.mall.web.admin.catalog.dto;

import com.rigour.mall.catalog.api.dto.Stats;
import java.util.List;

/**
 * 在售商品分页及整个渠道的货架统计。
 *
 * @param items 当前页的货架明细。
 * @param total 按相同筛选条件统计的货架总数。
 * @param page 当前页码，从 1 开始。
 * @param size 每页条数。
 * @param stats 整个小程序渠道的货架及品类统计，与当前筛选独立。
 */
public record CatalogListingPageResponse(List<CatalogListingResponse> items, long total, int page, int size,
                                         Stats stats) {}
