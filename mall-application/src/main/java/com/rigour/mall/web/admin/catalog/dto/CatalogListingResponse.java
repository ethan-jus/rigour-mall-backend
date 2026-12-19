package com.rigour.mall.web.admin.catalog.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.rigour.mall.catalog.api.dto.Listing;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.usecase.catalog.ListingOperationalData;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * 原型后台在售商品行，包含货架与运营补充数据。
 *
 * @param listing 保持原有平铺字段的货架信息与当前可用操作。
 * @param costPrice 默认供应商的有效基础单位报价，单位为人民币元，缺报价时为空。
 * @param supplierCode 商品默认供应商业务编码，未配置时为空。
 * @param supplierName 商品默认供应商名称，未配置时为空。
 * @param stockQuantity 启用仓库可用库存的基础件数，缺仓库账时为空。
 * @param stockWarning 是否触及所配置的安全库存阈值。
 * @param totalSalesQuantity 已成交或进入履约的订单商品订购件数。
 * @param netSalesQuantity 累计销量扣除已完成的实购退货件数，处理中及失败的退款不扣除。
 * @param publishingStatus 当前渠道的发布状态，供独立状态列展示。
 * @param productStatus 在售、停售或待发布的业务状态。
 */
public record CatalogListingResponse(
        @JsonUnwrapped Listing listing,
        @Schema(description = "默认供应商的有效基础单位报价，单位为人民币元", nullable = true) BigDecimal costPrice,
        @Schema(description = "商品默认供应商业务编码", nullable = true) String supplierCode,
        @Schema(description = "商品默认供应商名称", nullable = true) String supplierName,
        @Schema(description = "启用仓库的可用库存基础件数", nullable = true) Long stockQuantity,
        @Schema(description = "是否触及安全库存阈值") boolean stockWarning,
        @Schema(description = "已成交或进入履约的订单商品订购件数") long totalSalesQuantity,
        @Schema(description = "累计销量扣除已完成冲减或原路退款的退货件数") long netSalesQuantity,
        @Schema(description = "当前发布状态") PublishingStatus publishingStatus,
        @Schema(description = "商品在售、停售或待发布状态") ListingStatus productStatus) {

    public static CatalogListingResponse from(Listing listing, ListingOperationalData metrics) {
        PublishingStatus publishing = listing.status() == ListingStatus.ON_SALE
                ? PublishingStatus.PUBLISHED : PublishingStatus.UNPUBLISHED;
        return new CatalogListingResponse(listing, metrics == null ? null : metrics.costPrice(),
                metrics == null ? null : metrics.supplierCode(), metrics == null ? null : metrics.supplierName(),
                metrics == null ? null : metrics.stockQuantity(), metrics != null && metrics.stockWarning(),
                metrics == null ? 0 : metrics.totalSalesQuantity(), metrics == null ? 0 : metrics.netSalesQuantity(),
                publishing, listing.status());
    }
}
