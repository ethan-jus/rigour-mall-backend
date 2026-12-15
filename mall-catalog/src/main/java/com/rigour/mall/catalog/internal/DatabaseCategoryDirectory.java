package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.CategoryDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PageResponse;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseCategoryDirectory implements CategoryDirectory {
    private final CategoryMapper mapper;
    private final IdGenerator idGenerator;

    DatabaseCategoryDirectory(CategoryMapper mapper, IdGenerator idGenerator) {
        this.mapper = mapper;
        this.idGenerator = idGenerator;
    }

    @Override
    public PageResponse<CategoryItem> list(CategoryFilter filter) {
        int page = Math.max(1, filter.page());
        int size = Math.min(100, Math.max(1, filter.size()));
        String keyword = blankToNull(filter.keyword());
        String status = filter.status() == null ? null : filter.status().name();
        long offset = (long) (page - 1) * size;
        var items = mapper.selectPage(keyword, status, filter.published(), size, offset);
        long total = mapper.countPage(keyword, status, filter.published());
        return PageResponse.of(items, total, page, size);
    }

    @Override
    public CategorySummary summary() {
        var result = mapper.selectSummary();
        return result == null ? new CategorySummary(0, 0, 0) : result;
    }

    @Override
    public java.util.List<CategoryOption> options(boolean enabledOnly) {
        return mapper.selectOptions(enabledOnly);
    }

    @Override
    public CategoryItem get(long id) {
        var item = mapper.selectById(id);
        if (item == null) {
            throw BizException.notFound("品类不存在或已删除");
        }
        return item;
    }

    @Override
    @Transactional
    public CategoryItem create(CategorySaveCommand cmd, long operatorId) {
        String name = requiredText(cmd.name(), 80, "品类名称");
        long id = idGenerator.nextId();
        String code = resolveCode(cmd.code(), id);
        if (mapper.existsByCode(code)) {
            throw new BizException(ErrorCode.DUPLICATE_RESOURCE, "品类编码已存在：" + code);
        }
        int level = resolveLevel(cmd.parentId(), null);
        CategoryStatus status = cmd.status() == null ? CategoryStatus.DRAFT : cmd.status();
        boolean published = Boolean.TRUE.equals(cmd.published());
        if (published && status != CategoryStatus.ENABLED) {
            status = CategoryStatus.ENABLED;
        }
        boolean enabled = status == CategoryStatus.ENABLED;
        if (!enabled) {
            published = false;
        }
        mapper.insert(
                id,
                code,
                name,
                optionalText(cmd.shortName(), 40, "品类简称"),
                optionalText(cmd.alias(), 120, "品类别名"),
                optionalText(cmd.iconKey(), 512, "品类图标"),
                optionalText(cmd.description(), 500, "品类描述"),
                cmd.parentId(),
                level,
                cmd.sortOrder(),
                optionalText(cmd.defaultCreditTermCode(), 32, "默认账期编码"),
                cmd.defaultSupplierId(),
                status.name(),
                enabled,
                published,
                operatorId);
        return get(id);
    }

    @Override
    @Transactional
    public CategoryItem update(long id, long expectedVersion, CategorySaveCommand cmd, long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        CategoryItem existing = get(id);
        String name = requiredText(cmd.name(), 80, "品类名称");
        int level = resolveLevel(cmd.parentId(), id);
        CategoryStatus status = cmd.status() == null ? existing.status() : cmd.status();
        boolean published = cmd.published() == null ? existing.published() : cmd.published();
        boolean enabled = status == CategoryStatus.ENABLED;
        if (!enabled) {
            published = false;
        }
        int updated = mapper.updateByVersion(
                id,
                expectedVersion,
                name,
                optionalText(cmd.shortName(), 40, "品类简称"),
                optionalText(cmd.alias(), 120, "品类别名"),
                optionalText(cmd.iconKey(), 512, "品类图标"),
                optionalText(cmd.description(), 500, "品类描述"),
                cmd.parentId(),
                level,
                cmd.sortOrder(),
                optionalText(cmd.defaultCreditTermCode(), 32, "默认账期编码"),
                cmd.defaultSupplierId(),
                status.name(),
                enabled,
                published,
                operatorId);
        if (updated != 1) {
            throw BizException.versionConflict("品类已被其他同事修改，请刷新后重试");
        }
        return get(id);
    }

    @Override
    @Transactional
    public CategoryItem setPublished(long id, long expectedVersion, boolean published, long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        CategoryItem existing = get(id);
        CategoryStatus nextStatus = existing.status();
        if (published) {
            if (existing.status() == CategoryStatus.ARCHIVED) {
                throw BizException.stateConflict("已归档品类无法直接发布，请先编辑恢复为启用状态");
            }
            nextStatus = CategoryStatus.ENABLED;
        }
        boolean enabled = nextStatus == CategoryStatus.ENABLED;
        int updated = mapper.updatePublishedByVersion(
                id, expectedVersion, nextStatus.name(), enabled, published, operatorId);
        if (updated != 1) {
            throw BizException.versionConflict("品类已被其他同事修改，请刷新后重试");
        }
        return get(id);
    }

    @Override
    @Transactional
    public void delete(long id, long expectedVersion, long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        get(id);
        if (mapper.countActiveChildren(id) > 0) {
            throw BizException.stateConflict("该品类下仍存在子品类，请先移走或删除子品类");
        }
        if (mapper.countActiveProducts(id) > 0) {
            throw BizException.stateConflict("该品类下仍有关联商品，不允许删除，可先停用或取消发布");
        }
        int deleted = mapper.softDeleteByVersion(id, expectedVersion, operatorId);
        if (deleted != 1) {
            throw BizException.versionConflict("品类已被其他同事修改，请刷新后重试");
        }
    }

    private int resolveLevel(Long parentId, Long selfId) {
        if (parentId == null) {
            return 1;
        }
        if (selfId != null && selfId.equals(parentId)) {
            throw BizException.badRequest("上级品类不能选择自己");
        }
        CategoryItem parent = mapper.selectById(parentId);
        if (parent == null) {
            throw BizException.badRequest("指定的上级品类不存在");
        }
        if (parent.level() >= 3) {
            throw BizException.badRequest("品类最多支持 3 级层级");
        }
        return parent.level() + 1;
    }

    private String resolveCode(String raw, long id) {
        String value = blankToNull(raw);
        if (value == null) {
            String suffix = Long.toString(Math.abs(id % 1_000_000L));
            return "CAT" + String.format(Locale.ROOT, "%06d", Long.parseLong(suffix));
        }
        String normalized = value.toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9][A-Z0-9_-]{1,63}")) {
            throw BizException.badRequest("品类编码仅支持 2-64 位大写字母、数字、下划线或短横线");
        }
        return normalized;
    }

    private static String requiredText(String raw, int max, String label) {
        String value = blankToNull(raw);
        if (value == null || value.length() > max) {
            throw BizException.badRequest(label + "不能为空且不能超过 " + max + " 个字符");
        }
        return value;
    }

    private static String optionalText(String raw, int max, String label) {
        String value = blankToNull(raw);
        if (value != null && value.length() > max) {
            throw BizException.badRequest(label + "不能超过 " + max + " 个字符");
        }
        return value;
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip();
    }
}
