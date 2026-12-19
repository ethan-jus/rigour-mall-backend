package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.ProductDirectory.ImportKey;
import com.rigour.mall.catalog.api.ProductDirectory.ProductAttributeItem;
import com.rigour.mall.catalog.api.ProductDirectory.ProductItem;
import com.rigour.mall.catalog.api.ProductDirectory.ProductSkuItem;
import com.rigour.mall.catalog.api.ProductDirectory.ProductSummary;
import com.rigour.mall.catalog.api.ProductDirectory.SimpleProductOption;
import com.rigour.mall.catalog.api.dto.SaleableProductRow;
import java.math.BigDecimal;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface ProductMapper {
    List<SaleableProductRow> selectSaleableOptions(@Param("promotion") boolean promotion);

    List<ProductItem> selectPage(
            @Param("keyword") String keyword,
            @Param("categoryId") Long categoryId,
            @Param("masterStatus") String masterStatus,
            @Param("supplierId") Long supplierId,
            @Param("enabled") Boolean enabled,
            @Param("limit") int limit,
            @Param("offset") long offset);

    long countPage(
            @Param("keyword") String keyword,
            @Param("categoryId") Long categoryId,
            @Param("masterStatus") String masterStatus,
            @Param("supplierId") Long supplierId,
            @Param("enabled") Boolean enabled);

    ProductSummary selectSummary();

    List<Integer> existingImportRows(@Param("keys") List<ImportKey> keys);

    List<SimpleProductOption> selectSimpleOptions();

    ProductItem selectById(@Param("id") long id);

    boolean existsCategory(@Param("categoryId") long categoryId);

    boolean existsByCode(@Param("code") String code);

    boolean existsSkuCode(@Param("skuCode") String skuCode, @Param("excludeSkuId") Long excludeSkuId);

    int insertSpu(
            @Param("id") long id,
            @Param("code") String code,
            @Param("name") String name,
            @Param("shortName") String shortName,
            @Param("categoryId") long categoryId,
            @Param("supplierId") Long supplierId,
            @Param("brandName") String brandName,
            @Param("description") String description,
            @Param("imageKey") String imageKey,
            @Param("unitName") String unitName,
            @Param("auxUnitName") String auxUnitName,
            @Param("boxRatio") int boxRatio,
            @Param("taxRate") String taxRate,
            @Param("needCert") boolean needCert,
            @Param("leadTimeDays") Integer leadTimeDays,
            @Param("tags") String tags,
            @Param("remark") String remark,
            @Param("masterStatus") String masterStatus,
            @Param("enabled") boolean enabled,
            @Param("operatorId") long operatorId);

    int updateSpuByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("name") String name,
            @Param("shortName") String shortName,
            @Param("categoryId") long categoryId,
            @Param("supplierId") Long supplierId,
            @Param("brandName") String brandName,
            @Param("description") String description,
            @Param("imageKey") String imageKey,
            @Param("unitName") String unitName,
            @Param("auxUnitName") String auxUnitName,
            @Param("boxRatio") int boxRatio,
            @Param("taxRate") String taxRate,
            @Param("needCert") boolean needCert,
            @Param("leadTimeDays") Integer leadTimeDays,
            @Param("tags") String tags,
            @Param("remark") String remark,
            @Param("masterStatus") String masterStatus,
            @Param("enabled") boolean enabled,
            @Param("operatorId") long operatorId);

    int updateSpuStatusByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("enabled") boolean enabled,
            @Param("masterStatus") String masterStatus,
            @Param("operatorId") long operatorId);

    long countActiveListings(@Param("spuId") long spuId);

    int softDeleteSpuByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("operatorId") long operatorId);

    List<ProductAttributeItem> selectAttributes(@Param("spuId") long spuId);

    void deleteAttributesBySpu(@Param("spuId") long spuId);

    void insertAttribute(
            @Param("id") long id,
            @Param("spuId") long spuId,
            @Param("attrName") String attrName,
            @Param("attrValue") String attrValue,
            @Param("showFront") boolean showFront,
            @Param("sortOrder") int sortOrder,
            @Param("operatorId") long operatorId);

    List<ProductSkuItem> selectSkus(@Param("spuId") long spuId);

    void insertSku(
            @Param("id") long id,
            @Param("spuId") long spuId,
            @Param("skuCode") String skuCode,
            @Param("specSummary") String specSummary,
            @Param("basePrice") BigDecimal basePrice,
            @Param("costPrice") BigDecimal costPrice,
            @Param("piecesPerBox") int piecesPerBox,
            @Param("saleUom") String saleUom,
            @Param("minSaleQty") int minSaleQty,
            @Param("barcode") String barcode,
            @Param("status") String status,
            @Param("operatorId") long operatorId);

    int updateSku(
            @Param("id") long id,
            @Param("spuId") long spuId,
            @Param("specSummary") String specSummary,
            @Param("basePrice") BigDecimal basePrice,
            @Param("costPrice") BigDecimal costPrice,
            @Param("piecesPerBox") int piecesPerBox,
            @Param("saleUom") String saleUom,
            @Param("minSaleQty") int minSaleQty,
            @Param("barcode") String barcode,
            @Param("status") String status,
            @Param("operatorId") long operatorId);

    void disableMissingSkus(
            @Param("spuId") long spuId,
            @Param("keepIds") List<Long> keepIds,
            @Param("operatorId") long operatorId);

    void disableAllSkusBySpu(@Param("spuId") long spuId, @Param("operatorId") long operatorId);
}
