package com.rigour.mall.catalog.api;

import com.rigour.mall.foundation.PageResponse;
import java.time.LocalDateTime;

/**
 * 05 品类管理公开契约（归属 mall-catalog 模块）。
 */
public interface CategoryDirectory {
    enum CategoryStatus {
        DRAFT,
        ENABLED,
        DISABLED,
        ARCHIVED
    }

    record CategoryItem(
            long id,
            String code,
            String name,
            String shortName,
            String alias,
            String iconKey,
            String description,
            Long parentId,
            int level,
            int sortOrder,
            String defaultCreditTermCode,
            Long defaultSupplierId,
            CategoryStatus status,
            boolean enabled,
            boolean published,
            long productCount,
            long version,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            String creatorName,
            String updaterName,
            String defaultSupplierName) {}

    record CategorySummary(long total, long published, long unpublished) {}

    record CategoryOption(long id, String code, String name, String shortName, boolean enabled, boolean published) {}

    record CategoryFilter(String keyword, CategoryStatus status, Boolean published, int page, int size) {}

    record CategorySaveCommand(
            String code,
            String name,
            String shortName,
            String alias,
            String iconKey,
            String description,
            Long parentId,
            int sortOrder,
            String defaultCreditTermCode,
            Long defaultSupplierId,
            CategoryStatus status,
            Boolean published) {}

    PageResponse<CategoryItem> list(CategoryFilter filter);

    CategorySummary summary();

    java.util.List<CategoryOption> options(boolean enabledOnly);

    CategoryItem get(long id);

    CategoryItem create(CategorySaveCommand command, long operatorId);

    CategoryItem update(long id, long expectedVersion, CategorySaveCommand command, long operatorId);

    CategoryItem setPublished(long id, long expectedVersion, boolean published, long operatorId);

    void delete(long id, long expectedVersion, long operatorId);
}
