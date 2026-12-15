package com.rigour.mall.web.admin.catalog;

import com.rigour.mall.catalog.api.ProductDirectory;
import com.rigour.mall.catalog.api.ProductDirectory.AttributeInput;
import com.rigour.mall.catalog.api.ProductDirectory.MasterStatus;
import com.rigour.mall.catalog.api.ProductDirectory.ProductDetail;
import com.rigour.mall.catalog.api.ProductDirectory.ProductFilter;
import com.rigour.mall.catalog.api.ProductDirectory.ProductItem;
import com.rigour.mall.catalog.api.ProductDirectory.ProductSaveCommand;
import com.rigour.mall.catalog.api.ProductDirectory.ProductSummary;
import com.rigour.mall.catalog.api.ProductDirectory.SimpleProductOption;
import com.rigour.mall.catalog.api.ProductDirectory.SkuInput;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.catalog.ListingImageLinks;
import com.rigour.mall.usecase.catalog.ManageListings;
import com.rigour.mall.web.admin.catalog.dto.SaleableProductResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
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
            List<AttributeInput> attributes,
            List<SkuInput> skus) {}

    public record UpdateStatusRequest(
            @NotNull(message = "版本号不能为空") @Min(1) Long version,
            @NotNull(message = "启用状态不能为空") Boolean enabled,
            MasterStatus masterStatus) {}

    private final ProductDirectory products;
    private final StaffPlatform staff;
    private final ManageListings listings;
    private final ListingImageLinks imageLinks;

    public AdminProductController(ProductDirectory products, StaffPlatform staff,
                                  ManageListings listings, ListingImageLinks imageLinks) {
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

    @Operation(operationId = "catalogAdminSaleableProducts", summary = "查询可售且启用的商品（新增在售商品选品）",
            description = "需要全局 onSale 和 onSale.create 权限。无需参数，不分页。按主档返回启用规格，"
                    + "已添加的规格标记为 alreadyListed。选品不写入货架，保存新增后进入后台列表，发布后小程序可见。")
    @GetMapping("/saleable-options")
    @PreAuthorize("hasAuthority('onSale') and hasAuthority('onSale.create')")
    public List<SaleableProductResponse> saleableOptions(@Parameter(hidden = true) @RequestAttribute Actor actor) {
        listings.requireCreate(actor);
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
    @ResponseStatus(HttpStatus.CREATED)
    public ProductDetail create(
            @RequestAttribute Actor actor,
            @Valid @RequestBody SaveProductRequest req) {
        var saved = products.create(toCommand(req), actor.access().id());
        staff.record(
                actor,
                "商品列表",
                "新增商品",
                saved.product().code() + " · " + saved.product().name(),
                true);
        return saved;
    }

    @Operation(summary = "编辑商品主档、属性参数及规格 SKU")
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('products.edit')")
    public ProductDetail update(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody SaveProductRequest req) {
        long version = req.version() == null ? 0L : req.version();
        var saved = products.update(id, version, toCommand(req), actor.access().id());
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
        var existing = products.get(id).product();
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
