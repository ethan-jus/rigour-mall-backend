package com.rigour.mall.web.admin.catalog;

import com.rigour.mall.catalog.api.SaleError;
import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.dto.Filters;
import com.rigour.mall.catalog.api.dto.Saved;
import com.rigour.mall.catalog.api.dto.SkuOption;
import com.rigour.mall.catalog.api.dto.StatusChange;
import com.rigour.mall.catalog.api.enums.ListingDuplicateStrategy;
import com.rigour.mall.catalog.api.enums.ListingImportMode;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.config.CatalogRequestLogFilter;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.catalog.ListingImageLinks;
import com.rigour.mall.usecase.catalog.ListingImageUploads;
import com.rigour.mall.usecase.catalog.ListingImports;
import com.rigour.mall.usecase.catalog.ListingOperations;
import com.rigour.mall.usecase.catalog.ManageListings;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingCreateRequest;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingImageUploadResponse;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingImportError;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingImportResponse;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingPageResponse;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingResponse;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingStatusRequest;
import com.rigour.mall.web.admin.catalog.dto.CatalogListingUpdateRequest;
import com.rigour.mall.web.admin.catalog.dto.CatalogSkuOptionResponse;
import com.rigour.mall.web.admin.catalog.dto.CategoryOption;
import com.rigour.mall.web.admin.catalog.dto.CategoryOptions;
import com.rigour.mall.web.admin.catalog.dto.ListingSupplierOptions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "后台在售商品")
@RestController
@RequestMapping("/api/admin/v1/catalog")
@PreAuthorize("hasAuthority('onSale')")
public class AdminCatalogController {
    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final String XLS = "application/vnd.ms-excel";

    private final ListingCatalog catalog;
    private final ManageListings manage;
    private final ListingImageUploads uploads;
    private final ListingImageLinks imageLinks;
    private final ListingImports imports;
    private final ListingOperations operations;

    AdminCatalogController(ListingCatalog catalog, ManageListings manage, ListingImageUploads uploads,
                           ListingImageLinks imageLinks, ListingImports imports, ListingOperations operations) {
        this.catalog = catalog;
        this.manage = manage;
        this.uploads = uploads;
        this.imageLinks = imageLinks;
        this.imports = imports;
        this.operations = operations;
    }

    @Operation(operationId = "catalogAdminListListings", summary = "在售商品列表",
            description = "按商品名称、品类、状态和默认供应商分页筛选，按在售记录创建时间、主键倒序，返回当前渠道的货架统计和运营数据。")
    @GetMapping("/listings")
    CatalogListingPageResponse list(
            @RequestAttribute Actor actor,
            @RequestParam(required = false) String productName,
            @RequestParam(required = false) String categoryCode,
            @RequestParam(required = false) ListingStatus status,
            @RequestParam(required = false) String supplierCode,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        limit(productName, 100, "productName", "商品名称");
        limit(categoryCode, 64, "categoryCode", "品类编码");
        limit(supplierCode, 64, "supplierCode", "供应商编码");
        var action = manage.actions(actor);
        var filters = new Filters(productName, categoryCode, status, supplierCode,
                operations.supplierMissing(supplierCode), page, size);
        var result = imageLinks.attach(catalog.list(filters, action));
        var data = operations.metrics(result.items());
        return new CatalogListingPageResponse(result.items().stream()
                .map(row -> CatalogListingResponse.from(row, data.get(row.skuCode()))).toList(),
                result.total(), result.page(), result.size(), result.stats());
    }

    @Operation(operationId = "catalogAdminListingSupplierOptions", summary = "在售商品供应商查询")
    @GetMapping("/listings/supplier-options")
    ListingSupplierOptions supplierOptions(@RequestAttribute Actor actor) {
        manage.actions(actor);
        return new ListingSupplierOptions(operations.suppliers());
    }

    @Operation(operationId = "catalogAdminGetListing", summary = "在售商品详情",
            description = "按在售商品编号查询货架、当前版本和可执行操作。")
    @GetMapping("/listings/{saleProductNo}")
    CatalogListingResponse detail(@RequestAttribute Actor actor, @PathVariable String saleProductNo) {
        limit(saleProductNo, 40, "saleProductNo", "在售商品编号");
        var row = imageLinks.attach(catalog.detail(saleProductNo, manage.actions(actor)));
        return CatalogListingResponse.from(row, operations.metrics(List.of(row)).get(row.skuCode()));
    }

    @Operation(operationId = "catalogAdminCreateListing", summary = "在售商品新增",
            description = "从有效商品中选择一个 SKU，保存货架配置和图片键。")
    @PostMapping("/listings")
    @ResponseStatus(HttpStatus.CREATED)
    Saved create(
            @RequestAttribute Actor actor,
            @RequestHeader(IDEMPOTENCY_KEY) String requestKey,
            @Valid @RequestBody CatalogListingCreateRequest input,
            HttpServletRequest request) {
        input.checkFields(SaleError.LISTING_NUMBER_ASSIGNED);
        ListingStatus status = input.status == null ? ListingStatus.PENDING : input.status;
        CatalogRequestLogFilter.recordWriteDetails(request, Map.of(
                "status", status, "saleUnitMode", input.saleUnitMode, "boxQty", input.boxQty,
                "casePackQty", input.casePackQty == null ? "DEFAULT" : input.casePackQty, "imageCount", input.imageFileKeys.size()), input.productCode, input.skuCode);
        return manage.create(actor, input.edit(), requestKey);
    }

    @Operation(operationId = "catalogAdminUpdateListing", summary = "在售商品资料变更",
            description = "按版本更新售卖单位、箱规、描述和图集。有状态权限可同时发布。"
                    + "仅从未发布且无引用的待发布草稿允许换规格，须同时传入目标 productCode 和 skuCode。")
    @PutMapping("/listings/{saleProductNo}")
    Saved update(
            @RequestAttribute Actor actor,
            @PathVariable String saleProductNo,
            @RequestHeader(IDEMPOTENCY_KEY) String requestKey,
            @Valid @RequestBody CatalogListingUpdateRequest input,
            HttpServletRequest request) {
        CatalogRequestLogFilter.recordWriteDetails(request, Map.of(
                "version", input.version(), "saleUnitMode", input.saleUnitMode(), "boxQty", input.boxQty(),
                "casePackQty", input.casePackQty() == null ? "DEFAULT" : input.casePackQty(), "imageCount", input.imageFileKeys().size(), "status", input.status() == null ? "UNCHANGED" : input.status()),
                input.productCode(), input.skuCode());
        limit(saleProductNo, 40, "saleProductNo", "在售商品编号");
        return manage.update(actor, saleProductNo, input.version(), input.edit(), requestKey);
    }

    @Operation(operationId = "catalogAdminChangeListingStatus", summary = "在售商品发布状态变更",
            description = "按当前版本流转在售状态，并返回更新后的版本。支持发布、取消发布和停售。")
    @PatchMapping("/listings/{saleProductNo}/status")
    StatusChange changeStatus(
            @RequestAttribute Actor actor,
            @PathVariable String saleProductNo,
            @RequestHeader(IDEMPOTENCY_KEY) String requestKey,
            @Valid @RequestBody CatalogListingStatusRequest input,
            HttpServletRequest request) {
        CatalogRequestLogFilter.recordWriteDetails(request, Map.of(
                "status", input.status(), "version", input.version()), null, null);
        limit(saleProductNo, 40, "saleProductNo", "在售商品编号");
        return manage.changeStatus(actor, saleProductNo, input.version(), input.status(), requestKey);
    }

    @Operation(operationId = "catalogAdminDeleteListing", summary = "在售商品草稿删除",
            description = "按货架版本软删除从未发布的待发布草稿及图集。相同幂等请求可以安全重试。")
    @DeleteMapping("/listings/{saleProductNo}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestAttribute Actor actor, @PathVariable String saleProductNo, @RequestParam long version,
                @RequestHeader(IDEMPOTENCY_KEY) String requestKey, HttpServletRequest request) {
        limit(saleProductNo, 40, "saleProductNo", "在售商品编号");
        CatalogRequestLogFilter.recordWriteDetails(request, Map.of("version", version), null, null);
        manage.delete(actor, saleProductNo, version, requestKey);
    }

    @Operation(operationId = "catalogAdminDownloadListingTemplate", summary = "在售商品导入模板下载",
            description = "在售页的批量导入权限可下载十列 XLS 模板。示例行不会导入。商品名称列可填写准确的主档名称或 SKU 编码。")
    @ApiResponse(responseCode = "200", description = "在售商品-导入模板.xls",
            headers = @Header(name = "Content-Disposition", description = "UTF-8 下载文件名"),
            content = @Content(mediaType = XLS, schema = @Schema(type = "string", format = "binary")))
    @PreAuthorize("hasAuthority('onSale') and hasAuthority('onSale.import')")
    @GetMapping(path = "/listings/import-template", produces = XLS)
    ResponseEntity<byte[]> importTemplate(@RequestAttribute Actor actor) {
        byte[] file = imports.template(actor);
        var disposition = ContentDisposition.attachment()
                .filename("在售商品-导入模板.xls", StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.parseMediaType(XLS)).contentLength(file.length).body(file);
    }

    @Operation(operationId = "catalogAdminSubmitListingImport", summary = "在售商品批量导入",
            description = "支持十列 XLSX、XLS、CSV（UTF-8 或 GB18030）和原 SKU 编码工作簿。最多处理 500 个非空数据行，文件最大 8 MiB。"
                    + "同文件重复 SKU 跳过保留首行，覆盖保留末行。仅 CREATE_OR_UPDATE + OVERWRITE 且具备 onSale.edit 才更新已有货架。"
                    + "十列模板按商品名称或 SKU 匹配，新增只建待发布草稿。已有货架仅更新显式填写的单个/整箱和商品或发布状态。"
                    + "变更状态需 onSale.status，发布须满足主档、品类及图文要求。其他列不写入，无变更跳过，状态冲突或版本变化按行失败。"
                    + "原 SKU 模板覆盖仍须提供当前版本。")
    @PreAuthorize("hasAuthority('onSale') and hasAuthority('onSale.import')")
    @PostMapping(path = "/listings/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    CatalogListingImportResponse importListings(
            @RequestAttribute Actor actor, @RequestPart("file") MultipartFile file,
            @Parameter(schema = @Schema(implementation = ListingImportMode.class)) @RequestPart("importMode") String importMode,
            @Parameter(schema = @Schema(implementation = ListingDuplicateStrategy.class))
            @RequestPart("duplicateStrategy") String duplicateStrategy,
            @RequestHeader(IDEMPOTENCY_KEY) String requestKey, HttpServletRequest request) {
        ListingImportMode mode;
        ListingDuplicateStrategy strategy;
        try {
            mode = ListingImportMode.valueOf(importMode.strip());
        } catch (IllegalArgumentException invalid) {
            throw SaleError.LISTING_IMPORT_MODE_INVALID.field("importMode");
        }
        try {
            strategy = ListingDuplicateStrategy.valueOf(duplicateStrategy.strip());
        } catch (IllegalArgumentException invalid) {
            throw SaleError.LISTING_IMPORT_STRATEGY_INVALID.field("duplicateStrategy");
        }
        // 只记录允许的扩展名，不把可能包含个人信息的原文件名或文件内容写入日志。
        String name = file.getOriginalFilename();
        String extension = name == null ? "" : name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String format = switch (extension) {
            case "csv", "xls", "xlsx" -> extension;
            default -> "unknown";
        };
        CatalogRequestLogFilter.recordWriteDetails(request,
                Map.of("importMode", mode, "duplicateStrategy", strategy, "sizeBytes", file.getSize(),
                        "fileFormat", format), null, null);
        var outcome = imports.submit(actor, file, mode, strategy, requestKey);
        return new CatalogListingImportResponse(outcome.createdCount(), outcome.updatedCount(), outcome.skippedCount(),
                outcome.failedCount(), outcome.errors().stream()
                        .map(error -> new CatalogListingImportError(error.rowNumber(), error.message())).toList());
    }

    @Operation(operationId = "catalogAdminUploadImages", summary = "在售商品效果图上传",
            description = "上传 1 至 10 张 JPEG、PNG 或 WebP 图片，每张最多 8 MiB。返回公开对象键和预览地址。")
    @PostMapping(path = "/listing-images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    List<CatalogListingImageUploadResponse> uploadImages(
            @RequestAttribute Actor actor, @RequestPart("files") List<MultipartFile> files,
            HttpServletRequest request) {
        long totalSize = files.stream().mapToLong(MultipartFile::getSize).sum();
        CatalogRequestLogFilter.recordWriteDetails(request, Map.of(
                "fileCount", files.size(), "sizeBytes", totalSize), null, null);
        return uploads.upload(actor, files).stream().map(image -> new CatalogListingImageUploadResponse(
                image.fileName(), image.objectKey(), image.publicUrl(), image.contentType(), image.sizeBytes())).toList();
    }

    @Operation(operationId = "catalogAdminListListingCandidates", summary = "上架候选商品规格查询",
            description = "需要全局 onSale。LISTING 另需全局 onSale.create，排除其他货架已使用的 SKU。"
                    + "PROMOTION 另需全局 onSale.promotions，允许选择已上架或未上架的有效 SKU。")
    @GetMapping("/products/options")
    PageResponse<CatalogSkuOptionResponse> options(
            @RequestAttribute Actor actor,
            @RequestParam(defaultValue = "LISTING") String scene,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String saleProductNo,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        manage.actions(actor);
        if (!"LISTING".equals(scene) && !"PROMOTION".equals(scene)) {
            throw SaleError.LISTING_PICKER_SCENE_INVALID.field("scene");
        }
        limit(keyword, 100, "keyword", "选品关键词");
        boolean promotion = "PROMOTION".equals(scene);
        manage.requirePicker(actor, promotion);
        if (!promotion) {
            limit(saleProductNo, 40, "saleProductNo", "在售商品编号");
        }
        var candidates = catalog.skuOptions(keyword, promotion ? null : saleProductNo, promotion, page, size);
        Map<String, String> supplierNames = promotion ? Map.of() : operations.supplierNames(
                candidates.items().stream().map(SkuOption::skuCode).toList());
        return PageResponse.of(candidates.items().stream()
                .map(sku -> new CatalogSkuOptionResponse(sku, supplierNames.get(sku.skuCode()))).toList(),
                candidates.total(), candidates.page(), candidates.size());
    }

    @Operation(operationId = "catalogAdminCategoryOptions", summary = "在售商品品类查询",
            description = "返回未删除的品类编码和名称，可指定仅显示已启用品类。")
    @GetMapping("/categories/options")
    CategoryOptions categoryOptions(@RequestAttribute Actor actor,
                                    @RequestParam(defaultValue = "false") boolean enabledOnly) {
        manage.actions(actor);
        return new CategoryOptions(catalog.categoryOptions(enabledOnly).stream()
                .map(category -> new CategoryOption(category.categoryCode(), category.categoryName()))
                .toList());
    }

    private static void limit(String value, int maxLength, String field, String label) {
        if (value != null && value.length() > maxLength) {
            var reason = SaleError.LISTING_FILTER_TOO_LONG;
            throw reason.field(field, reason.detail().formatted(label, maxLength));
        }
    }
}
