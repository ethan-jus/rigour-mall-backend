package com.rigour.mall.catalog.api;

import com.rigour.mall.catalog.api.dto.SaleableProductRow;
import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 06 商品主档（SPU / SKU / 属性）公开契约（归属 mall-catalog 模块）。
 */
public interface ProductDirectory {
    enum MasterStatus {
        DRAFT,
        ACTIVE,
        DISCONTINUED
    }

    enum SkuStatus {
        ENABLED,
        DISABLED
    }

    record ProductAttributeItem(long id, String attrName, String attrValue, boolean showFront, int sortOrder) {}

    record ProductSkuItem(
            long id,
            String skuCode,
            String specSummary,
            BigDecimal basePrice,
            BigDecimal costPrice,
            int piecesPerBox,
            String saleUom,
            int minSaleQty,
            String barcode,
            SkuStatus status,
            long version) {}

    record ProductItem(
            long id,
            String code,
            String name,
            String shortName,
            long categoryId,
            String categoryName,
            Long supplierId,
            String brandName,
            String description,
            String imageKey,
            String unitName,
            String auxUnitName,
            int boxRatio,
            String taxRate,
            boolean needCert,
            Integer leadTimeDays,
            String tags,
            String remark,
            MasterStatus masterStatus,
            boolean enabled,
            long skuCount,
            BigDecimal minBasePrice,
            BigDecimal minCostPrice,
            long version,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            String creatorName,
            String updaterName,
            String supplierName) {}

    record ProductDetail(
            ProductItem product,
            List<ProductAttributeItem> attributes,
            List<ProductSkuItem> skus) {}

    record ProductSummary(long total, long active, long inactive) {}

    record SimpleProductOption(
            long id,
            String code,
            String name,
            String categoryName,
            String unitName,
            BigDecimal minCostPrice,
            BigDecimal minBasePrice) {}

    record ProductFilter(
            String keyword,
            Long categoryId,
            MasterStatus masterStatus,
            Long supplierId,
            Boolean enabled,
            int page,
            int size) {}

    record AttributeInput(String attrName, String attrValue, boolean showFront, int sortOrder) {}

    record SkuInput(
            Long id,
            String skuCode,
            String specSummary,
            BigDecimal basePrice,
            BigDecimal costPrice,
            Integer piecesPerBox,
            String saleUom,
            Integer minSaleQty,
            String barcode,
            SkuStatus status) {}

    record ProductSaveCommand(
            String code,
            String name,
            String shortName,
            long categoryId,
            Long supplierId,
            String brandName,
            String description,
            String imageKey,
            String unitName,
            String auxUnitName,
            Integer boxRatio,
            String taxRate,
            Boolean needCert,
            Integer leadTimeDays,
            String tags,
            String remark,
            MasterStatus masterStatus,
            Boolean enabled,
            List<AttributeInput> attributes,
            List<SkuInput> skus) {}

    PageResponse<ProductItem> list(ProductFilter filter);

    ProductSummary summary();

    record ImportKey(int line, String skuCode, String categoryCode, String name, String spec) {}

    List<Integer> existingImportRows(List<ImportKey> keys);

    List<SimpleProductOption> simpleOptions();

    /** 新增在售商品不分页选品，保留原有主档和启用规格。 */
    default List<SaleableProductRow> saleableOptions() {
        return saleableOptions(false);
    }

    /** 管理端验证场景权限后一次取数。促销仅返回完整品类链已发布的有效规格，箱规与结算一致。无匹配返回空列表，查询失败向上抛出。 */
    List<SaleableProductRow> saleableOptions(boolean promotion);

    ProductDetail get(long id);

    ProductDetail create(ProductSaveCommand command, long operatorId);

    ProductDetail update(long id, long expectedVersion, ProductSaveCommand command, long operatorId);

    ProductItem updateStatus(
            long id,
            long expectedVersion,
            boolean enabled,
            MasterStatus masterStatus,
            long operatorId);

    void delete(long id, long expectedVersion, long operatorId);
}
