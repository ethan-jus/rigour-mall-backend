package com.rigour.mall.web.admin.catalog.dto;

import com.rigour.mall.catalog.api.dto.SaleableProductRow;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 在售商品新增页使用的可售主档及其启用规格，不暴露成本价、采购报价或私桶文件。 */
public record SaleableProductResponse(
        @Schema(description = "商品主档编码") String productCode,
        @Schema(description = "商品名称，可在新增页按名称搜索") String productName,
        @Schema(description = "所属品类编码") String categoryCode,
        @Schema(description = "所属品类名称，已删除时为空", nullable = true) String categoryName,
        @Schema(description = "所属品类是否启用，发布时另校验完整品类路径") boolean categoryEnabled,
        @Schema(description = "默认供应商编码，未配置时为空", nullable = true) String supplierCode,
        @Schema(description = "默认供应商名称，未配置或已删除时为空", nullable = true) String supplierName,
        @Schema(description = "基础计量单位") String baseUnit,
        @Schema(description = "主档商品描述，用于预填并允许调整", nullable = true) String description,
        @Schema(description = "主档效果图，缺失或无法解析为公图时为空", nullable = true) SaleableProductImage image,
        @Schema(description = "全部启用规格，无启用规格时为空数组") List<SaleableSkuResponse> skus) {

    /** 按商品编码归组，保留主档顺序。同名商品不得混用规格，主图每个商品只解析一次。 */
    public static List<SaleableProductResponse> from(
            List<SaleableProductRow> rows, Function<String, String> publicUrl) {
        var grouped = rows.stream().collect(Collectors.groupingBy(
                SaleableProductRow::productCode, LinkedHashMap::new, Collectors.toList()));
        return grouped.values().stream().map(group -> {
            var product = group.getFirst();
            String key = product.imageKey();
            String url = key == null || key.isBlank() ? null : publicUrl.apply(key);
            var image = url == null ? null : new SaleableProductImage(key, url);
            var skus = group.stream().filter(row -> row.skuCode() != null)
                    .map(SaleableSkuResponse::from).toList();
            return new SaleableProductResponse(product.productCode(), product.productName(), product.categoryCode(),
                    product.categoryName(), product.categoryEnabled(), product.supplierCode(), product.supplierName(),
                    product.baseUnit(), product.description(), image, skus);
        }).toList();
    }
}
