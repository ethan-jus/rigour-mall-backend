package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.CategoryDirectory.CategoryItem;
import com.rigour.mall.catalog.api.CategoryDirectory.CategoryOption;
import com.rigour.mall.catalog.api.CategoryDirectory.CategorySummary;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface CategoryMapper {
    List<CategoryItem> selectPage(
            @Param("keyword") String keyword,
            @Param("status") String status,
            @Param("published") Boolean published,
            @Param("limit") int limit,
            @Param("offset") long offset);

    long countPage(
            @Param("keyword") String keyword,
            @Param("status") String status,
            @Param("published") Boolean published);

    CategorySummary selectSummary();

    List<CategoryOption> selectOptions(@Param("enabledOnly") boolean enabledOnly);

    CategoryItem selectById(@Param("id") long id);

    CategoryItem lockCategory(@Param("id") long id);

    List<String> lockChildren(@Param("code") String code);

    void updateLevel(@Param("code") String code, @Param("level") int level, @Param("operatorId") long operatorId);

    boolean existsByCode(@Param("code") String code);

    int insert(
            @Param("id") long id,
            @Param("code") String code,
            @Param("name") String name,
            @Param("shortName") String shortName,
            @Param("alias") String alias,
            @Param("iconKey") String iconKey,
            @Param("description") String description,
            @Param("parentId") Long parentId,
            @Param("level") int level,
            @Param("sortOrder") int sortOrder,
            @Param("defaultCreditTermCode") String defaultCreditTermCode,
            @Param("defaultSupplierId") Long defaultSupplierId,
            @Param("status") String status,
            @Param("enabled") boolean enabled,
            @Param("published") boolean published,
            @Param("operatorId") long operatorId);

    int updateByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("name") String name,
            @Param("shortName") String shortName,
            @Param("alias") String alias,
            @Param("iconKey") String iconKey,
            @Param("description") String description,
            @Param("parentId") Long parentId,
            @Param("level") int level,
            @Param("sortOrder") int sortOrder,
            @Param("defaultCreditTermCode") String defaultCreditTermCode,
            @Param("defaultSupplierId") Long defaultSupplierId,
            @Param("status") String status,
            @Param("enabled") boolean enabled,
            @Param("published") boolean published,
            @Param("operatorId") long operatorId);

    int updatePublishedByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("status") String status,
            @Param("enabled") boolean enabled,
            @Param("published") boolean published,
            @Param("operatorId") long operatorId);

    boolean hasLiveListings(@Param("id") long id);

    boolean hasSuppliers(@Param("categoryId") long categoryId);

    long countActiveProducts(@Param("categoryId") long categoryId);

    long countActiveChildren(@Param("categoryId") long categoryId);

    int softDeleteByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("operatorId") long operatorId);
}
