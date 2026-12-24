package com.rigour.mall.web.admin.catalog;

import com.rigour.mall.catalog.api.ProductDirectory.AttributeInput;
import com.rigour.mall.catalog.api.ProductDirectory.MasterStatus;
import com.rigour.mall.catalog.api.ProductDirectory.ProductDetail;
import com.rigour.mall.catalog.api.ProductDirectory.ProductFilter;
import com.rigour.mall.catalog.api.ProductDirectory.ProductItem;
import com.rigour.mall.catalog.api.ProductDirectory.ProductSaveCommand;
import com.rigour.mall.catalog.api.ProductDirectory.ProductSummary;
import com.rigour.mall.catalog.api.ProductDirectory.SimpleProductOption;
import com.rigour.mall.catalog.api.ProductDirectory.SkuInput;
import com.rigour.mall.catalog.api.ProductDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.dictionary.MasterDataOptions;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierOption;
import com.rigour.mall.usecase.catalog.ListingImageLinks;
import com.rigour.mall.usecase.catalog.ManageListings;
import com.rigour.mall.usecase.supply.SupplyAccess;
import com.rigour.mall.web.admin.MasterDataMapper;
import com.rigour.mall.web.admin.catalog.dto.SaleableProductResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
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
 * 06 商品主档（SPU / SKU / 属性参数）后台接口。
 */
@Tag(name = "商品列表", description = "商品主档 SPU、规格 SKU 及属性参数管理")
@RestController
@RequestMapping("/api/admin/v1/catalog/products")
@PreAuthorize("hasAuthority('products')")
public class AdminProductController {
    public record SaveProductRequest(
            Long version,
            @Size(max = 64) String code,
            @NotBlank(message = "商品名称不能为空") @Size(max = 128) String name,
            @Size(max = 64) String shortName,
            @NotNull(message = "商品品类不能为空") @Min(1) Long categoryId,
            Long supplierId,
            @Size(max = 80) String brandName,
            @Size(max = 1000) String description,
            @Size(max = 512) String imageKey,
            @Size(max = 32) String unitName,
            @Size(max = 32) String auxUnitName,
            @Min(1) Integer boxRatio,
            @Size(max = 16) String taxRate,
            Boolean needCert,
            @Min(0) Integer leadTimeDays,
            @Size(max = 255) String tags,
            @Size(max = 500) String remark,
            MasterStatus masterStatus,
            Boolean enabled,
            List<@NotNull AttributeInput> attributes,
            List<@NotNull SkuInput> skus) {}

    @Schema(name = "ProductStatusUpdate")
    public record UpdateStatusRequest(
            @NotNull(message = "版本号不能为空") @Min(1) Long version,
            @NotNull(message = "启用状态不能为空") Boolean enabled,
            MasterStatus masterStatus) {}

    private final ProductDirectory products;
    private final StaffPlatform staff;
    private final MasterDataOptions options;
    private final ManageListings listings;
    private final ListingImageLinks imageLinks;

    private final MasterDataMapper references;
    private final CosObjectStorage images;

    public AdminProductController(ProductDirectory products, StaffPlatform staff, MasterDataMapper references,
            CosObjectStorage images, ManageListings listings, ListingImageLinks imageLinks, MasterDataOptions options) {
        this.options = options;
        this.images = images;
        this.references = references;
        this.products = products;
        this.staff = staff;
        this.listings = listings;
        this.imageLinks = imageLinks;
    }

    @Operation(summary = "分页查询商品主档列表")
    @GetMapping
    public PageResponse<ProductItem> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) MasterStatus masterStatus,
            @RequestParam(required = false) Long supplierId,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return products.list(new ProductFilter(keyword, categoryId, masterStatus, supplierId, enabled, page, size));
    }

    @Operation(summary = "查询商品主档统计指标")
    @GetMapping("/summary")
    public ProductSummary summary() {
        return products.summary();
    }

    @Operation(summary = "查询商品主档轻量下拉选项（供供应商可供应商品选品）")
    @GetMapping("/simple-options")
    @PreAuthorize("hasAnyAuthority('products','suppliers','categories','onSale')")
    public List<SimpleProductOption> simpleOptions() {
        return products.simpleOptions();
    }

    @Operation(summary = "按商品 ID 或名称匹配有效供货商")
    @GetMapping("/supplier-matches")
    public List<SupplierOption> matching(@RequestParam(required = false) Long productId,
            @RequestParam(defaultValue = "") String name) {
        return references.matching(productId, name.strip());
    }

    public record StockView(boolean available, List<MasterDataMapper.Stock> items) {}

    @Operation(summary = "查询有权限仓库的商品库存")
    @GetMapping("/stock")
    public StockView stock(@RequestAttribute Actor actor) {
        var units = SupplyAccess.optionalUnits(actor, "warehouseDetail");
        return new StockView(!units.isEmpty(), units.isEmpty() ? List.of() : references.stock(units));
    }

    private void checkSupplier(Long id, Long productId, String name) {
        if (id != null && (references.lockActiveSupplier(id) == null
                || references.matching(productId, name.strip()).stream().noneMatch(s -> s.id() == id))) {
            throw BizException.badRequest("请选择该商品的有效供货商，无匹配时请先建档并维护报价");
        }
    }

    @Operation(operationId = "catalogAdminSaleableProducts", summary = "在售与促销选品目录",
            description = "需要全局 onSale。LISTING 另需全局 onSale.create 或 onSale.edit。"
                    + "不分页。默认 LISTING 按可售且启用主档返回启用规格，新增或换规格时排除其他货架占用的规格。"
                    + "PROMOTION 只另需全局 onSale.promotions，返回完整品类链已发布的有效规格，含已录入及未录入规格。"
                    + "促销场景的 defaultPackQty 按在售箱规或主档箱规返回，不提供主图、描述和供应商资料。")
    @GetMapping("/saleable-options")
    @PreAuthorize("hasAuthority('onSale') and hasAnyAuthority('onSale.create','onSale.edit','onSale.promotions')")
    public List<SaleableProductResponse> saleableOptions(
            @Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "选品场景，LISTING 新增在售或更换草稿规格，PROMOTION 促销规则",
                    schema = @Schema(allowableValues = {"LISTING", "PROMOTION"}))
            @RequestParam(defaultValue = "LISTING") String scene) {
        if ("PROMOTION".equals(scene)) {
            listings.requirePicker(actor, true);
            return SaleableProductResponse.from(products.saleableOptions(true), imageLinks::previewUrl);
        }
        if (!"LISTING".equals(scene)) {
            throw BizException.badRequest("scene", "请选择在售商品或促销规则选品场景");
        }
        listings.requireSaleableOptions(actor);
        return SaleableProductResponse.from(products.saleableOptions(), imageLinks::previewUrl);
    }

    @Operation(summary = "查询单个商品完整主档（含属性参数与 SKU 列表）")
    @GetMapping("/{id}")
    public ProductDetail detail(@PathVariable long id) {
        return products.get(id);
    }

    @Operation(summary = "新增商品主档及规格 SKU")
    @PostMapping
    @PreAuthorize("hasAuthority('products.create')")
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    public ProductDetail create(
            @RequestAttribute Actor actor,
            @Valid @RequestBody SaveProductRequest req) {
        if ((Boolean.TRUE.equals(req.enabled()) || req.masterStatus() != null && req.masterStatus() != MasterStatus.DRAFT)
                && !actor.access().permissions().containsKey("products.status")) {
            throw BizException.forbidden("没有设置商品状态权限");
        }
        checkSupplier(req.supplierId(), null, req.name());
        if (req.imageKey() != null && !req.imageKey().isBlank()) {
            images.requirePublicImageReference(req.imageKey());
        }
        var command = toCommand(req);
        options.product(command, null);
        var saved = products.create(command, actor.access().id());
        staff.record(
                actor,
                "商品列表",
                "新增商品",
                saved.product().code() + " · " + saved.product().name(),
                true);
        return saved;
    }

    @Operation(summary = "编辑商品主档、属性参数及规格 SKU")
    @Transactional
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('products.edit')")
    public ProductDetail update(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody SaveProductRequest req) {
        long version = req.version() == null ? 0L : req.version();
        var detail = products.get(id);
        var existing = detail.product();
        if (existing.version() != version) {
            throw BizException.versionConflict("商品已被修改，请刷新后重试");
        }
        if ((req.enabled() != null && req.enabled() != existing.enabled()
                || req.masterStatus() != null && req.masterStatus() != existing.masterStatus())
                && !actor.access().permissions().containsKey("products.status")) {
            throw BizException.forbidden("没有调整商品状态权限");
        }
        if (req.skus() != null && !actor.access().permissions().containsKey("products.status")) {
            for (var old : detail.skus()) {
                // 原型不显示已移除的规格。未提交的历史停用项保持原状，恢复仍须有状态权限。
                if (old.status() == ProductDirectory.SkuStatus.DISABLED
                        && req.skus().stream().noneMatch(row -> row.id() != null && row.id() == old.id())) continue;
                boolean retained = req.skus().stream().anyMatch(row -> row.id() != null && row.id() == old.id()
                        && (row.status() == null ? ProductDirectory.SkuStatus.ENABLED : row.status()) == old.status());
                if (!retained) throw BizException.forbidden("没有停用、移除或恢复已有规格的权限");
            }
        }
        if (!java.util.Objects.equals(req.supplierId(), existing.supplierId())) {
            checkSupplier(req.supplierId(), existing.name().equals(req.name().strip()) ? id : null, req.name());
        }
        if (req.imageKey() != null && !req.imageKey().isBlank() && !req.imageKey().equals(existing.imageKey())) {
            images.requirePublicImageReference(req.imageKey());
        }
        var command = toCommand(req);
        options.product(command, detail);
        var saved = products.update(id, version, command, actor.access().id());
        staff.record(
                actor,
                "商品列表",
                "编辑商品",
                saved.product().code() + " · " + saved.product().name(),
                true);
        return saved;
    }

    @Operation(summary = "启停商品或调整主档状态")
    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('products.status')")
    public ProductItem updateStatus(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody UpdateStatusRequest req) {
        var saved = products.updateStatus(
                id, req.version(), req.enabled(), req.masterStatus(), actor.access().id());
        staff.record(
                actor,
                "商品列表",
                Boolean.TRUE.equals(req.enabled()) ? "启用商品" : "停用商品",
                saved.code() + " · " + saved.name(),
                true);
        return saved;
    }

    @Operation(summary = "逻辑删除商品主档（无在售商品引用时允许）")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('products.delete')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @RequestParam long version) {
        var detail = products.get(id);
        var existing = detail.product();
        products.delete(id, version, actor.access().id());
        staff.record(
                actor,
                "商品列表",
                "删除商品",
                existing.code() + " · " + existing.name(),
                true);
    }

    private static ProductSaveCommand toCommand(SaveProductRequest req) {
        return new ProductSaveCommand(
                req.code(),
                req.name(),
                req.shortName(),
                req.categoryId(),
                req.supplierId(),
                req.brandName(),
                req.description(),
                req.imageKey(),
                req.unitName(),
                req.auxUnitName(),
                req.boxRatio(),
                req.taxRate(),
                req.needCert(),
                req.leadTimeDays(),
                req.tags(),
                req.remark(),
                req.masterStatus(),
                req.enabled(),
                req.attributes(),
                req.skus());
    }
}
