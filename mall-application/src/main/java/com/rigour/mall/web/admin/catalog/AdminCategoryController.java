package com.rigour.mall.web.admin.catalog;

import com.rigour.mall.catalog.api.CategoryDirectory.CategoryFilter;
import com.rigour.mall.catalog.api.CategoryDirectory.CategoryItem;
import com.rigour.mall.catalog.api.CategoryDirectory.CategoryOption;
import com.rigour.mall.catalog.api.CategoryDirectory.CategorySaveCommand;
import com.rigour.mall.catalog.api.CategoryDirectory.CategoryStatus;
import com.rigour.mall.catalog.api.CategoryDirectory.CategorySummary;
import com.rigour.mall.catalog.api.CategoryDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.web.admin.MasterDataMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 05 品类管理后台接口。
 */
@Tag(name = "品类管理", description = "商品品类的新增、编辑、发布与删除管理")
@RestController
@RequestMapping("/api/admin/v1/catalog/categories")
@PreAuthorize("hasAuthority('categories')")
public class AdminCategoryController {
    public record CreateCategoryRequest(
            @NotBlank(message = "品类名称不能为空") @Size(max = 80) String name,
            @NotBlank(message = "品类简称不能为空") @Size(max = 40) String shortName,
            @NotBlank(message = "品类别名不能为空") @Size(max = 120) String alias,
            @NotBlank(message = "请上传品类图") @Size(max = 512) String iconKey,
            @NotBlank(message = "品类描述不能为空") @Size(max = 500) String description,
            Long parentId,
            @NotNull(message = "请填写排序号") @Min(0) @jakarta.validation.constraints.Max(9999) Integer sortOrder,
            @Size(max = 32) String defaultCreditTermCode,
            @NotNull(message = "请选择默认供应商") Long defaultSupplierId,
            @NotNull(message = "请选择品类状态") CategoryStatus status,
            Boolean published) {}

    public record UpdateCategoryRequest(
            @NotNull(message = "版本号不能为空") @Min(1) Long version,
            @NotBlank(message = "品类名称不能为空") @Size(max = 80) String name,
            @Size(max = 40) String shortName,
            @Size(max = 120) String alias,
            @Size(max = 512) String iconKey,
            @Size(max = 500) String description,
            Long parentId,
            @Min(0) @jakarta.validation.constraints.Max(9999) Integer sortOrder,
            @Size(max = 32) String defaultCreditTermCode,
            Long defaultSupplierId,
            CategoryStatus status,
            Boolean published) {}

    public record PublishCategoryRequest(
            @NotNull(message = "版本号不能为空") @Min(1) Long version,
            @NotNull(message = "发布状态不能为空") Boolean published) {}

    private final CategoryDirectory categories;
    private final StaffPlatform staff;
    private final MasterDataMapper references;
    private final CosObjectStorage images;

    public AdminCategoryController(CategoryDirectory categories, StaffPlatform staff, MasterDataMapper references,
            CosObjectStorage images) {
        this.images = images;
        this.references = references;
        this.categories = categories;
        this.staff = staff;
    }

    @Operation(summary = "分页查询品类列表")
    @GetMapping
    @PreAuthorize("hasAnyAuthority('categories','products','onSale')")
    public PageResponse<CategoryItem> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) CategoryStatus status,
            @RequestParam(required = false) Boolean published,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return categories.list(new CategoryFilter(keyword, status, published, page, size));
    }

    @Operation(summary = "查询品类统计指标")
    @GetMapping("/summary")
    public CategorySummary summary() {
        return categories.summary();
    }

    @Operation(summary = "查询全量品类下拉选项（不分页，供品类/供应商/商品页实时联动）")
    @GetMapping("/all-options")
    @PreAuthorize("hasAnyAuthority('categories','suppliers','products','onSale')")
    public List<CategoryOption> allOptions(@RequestParam(defaultValue = "false") boolean enabledOnly) {
        return categories.options(enabledOnly);
    }

    @Operation(summary = "查询单个品类详情")
    @GetMapping("/{id}")
    public CategoryItem detail(@PathVariable long id) {
        return categories.get(id);
    }

    @Operation(summary = "新增品类", description = "品类 ID 和品类编码由系统在保存时生成，默认待发布。")
    @PostMapping
    @PreAuthorize("hasAuthority('categories.create')")
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryItem create(
            @RequestAttribute Actor actor,
            @Valid @RequestBody CreateCategoryRequest req) {
        if (Boolean.TRUE.equals(req.published()) && !actor.access().permissions().containsKey("categories.publish")) {
            throw BizException.forbidden("没有发布品类权限");
        }
        checkSupplier(req.defaultSupplierId());
        images.requirePublicImageReference(req.iconKey());
        var saved = categories.create(
                new CategorySaveCommand(
                        null,
                        req.name(),
                        req.shortName(),
                        req.alias(),
                        req.iconKey(),
                        req.description(),
                        req.parentId(),
                        req.sortOrder(),
                        req.defaultCreditTermCode(),
                        req.defaultSupplierId(),
                        req.status(),
                        req.published()),
                actor.access().id());
        staff.record(actor, "品类管理", "新增品类", saved.code() + " · " + saved.name(), true);
        return saved;
    }

    @Operation(summary = "编辑品类信息")
    @Transactional
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('categories.edit')")
    public CategoryItem update(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody UpdateCategoryRequest req) {
        var existing = categories.get(id);
        if (existing.version() != req.version()) {
            throw BizException.versionConflict("品类已被修改，请刷新后重试");
        }
        if (req.published() != null && req.published() != existing.published()
                && !actor.access().permissions().containsKey("categories.publish")) {
            throw BizException.forbidden("没有发布或取消发布品类权限");
        }
        if (!java.util.Objects.equals(req.defaultSupplierId(), existing.defaultSupplierId())) {
            checkSupplier(req.defaultSupplierId());
        }
        if (req.iconKey() != null && !req.iconKey().isBlank() && !req.iconKey().equals(existing.iconKey())) {
            images.requirePublicImageReference(req.iconKey());
        }
        var saved = categories.update(
                id,
                req.version(),
                new CategorySaveCommand(
                        null,
                        req.name(),
                        req.shortName(),
                        req.alias(),
                        req.iconKey(),
                        req.description(),
                        req.parentId() == null ? existing.parentId() : req.parentId(),
                        req.sortOrder() == null ? existing.sortOrder() : req.sortOrder(),
                        req.defaultCreditTermCode() == null ? existing.defaultCreditTermCode() : req.defaultCreditTermCode(),
                        req.defaultSupplierId(),
                        req.status(),
                        req.published()),
                actor.access().id());
        staff.record(actor, "品类管理", "编辑品类", saved.code() + " · " + saved.name(), true);
        return saved;
    }

    private void checkSupplier(Long id) {
        if (id != null && references.lockActiveSupplier(id) == null) {
            throw BizException.badRequest("请选择已启用且合作中的供应商");
        }
    }

    @Operation(summary = "发布或取消发布品类")
    @PutMapping("/{id}/publish")
    @PreAuthorize("hasAuthority('categories.publish')")
    public CategoryItem publish(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody PublishCategoryRequest req) {
        var saved = categories.setPublished(id, req.version(), req.published(), actor.access().id());
        staff.record(
                actor,
                "品类管理",
                Boolean.TRUE.equals(req.published()) ? "发布品类" : "取消发布品类",
                saved.code() + " · " + saved.name(),
                true);
        return saved;
    }

    @Operation(summary = "逻辑删除品类（无关联商品和子品类时允许）")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('categories.delete')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @RequestParam long version) {
        var existing = categories.get(id);
        categories.delete(id, version, actor.access().id());
        staff.record(actor, "品类管理", "删除品类", existing.code() + " · " + existing.name(), true);
    }
}
