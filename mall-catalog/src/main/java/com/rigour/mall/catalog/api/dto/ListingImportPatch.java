package com.rigour.mall.catalog.api.dto;

import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;

/**
 * 在售十列模板允许变更的货架字段，主档和运营统计列不参与写入。
 *
 * @param productReference 商品名称列中的准确名称或 SKU 编码
 * @param saleUnitMode 明确填写单个或整箱时的售卖方式，空值沿用当前方式
 * @param status 商品状态列指定的货架状态，空值时按发布状态处理
 * @param published 发布状态列，空值表示未指定，停售和待发布均属于未发布
 */
public record ListingImportPatch(String productReference, SaleUnitMode saleUnitMode, ListingStatus status,
                                 Boolean published) {
    /** 仅填未发布时取消在售商品的发布，已停售商品仍保持停售。两列均空时保留现状。 */
    public ListingStatus targetStatus(ListingStatus current) {
        if (status != null) {
            return status;
        }
        if (Boolean.TRUE.equals(published)) {
            return ListingStatus.ON_SALE;
        }
        return Boolean.FALSE.equals(published) && current == ListingStatus.ON_SALE ? ListingStatus.PENDING : current;
    }
}
