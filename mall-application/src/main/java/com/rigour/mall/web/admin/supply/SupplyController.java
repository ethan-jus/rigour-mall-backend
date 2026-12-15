package com.rigour.mall.web.admin.supply;

import com.rigour.mall.catalog.api.SkuDirectory.Sku;
import com.rigour.mall.catalog.api.SkuDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.EvidenceStore;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.usecase.supply.SupplyAccess;
import com.rigour.mall.usecase.supply.StockPlanWorkflow;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import java.util.Set;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@Tag(name = "仓配选项与受控凭证")
@RequestMapping("/api/admin/v1/supply")
@ApiResponse(responseCode = "403", description = "缺少办理权限")
class SupplyController {
    record Product(String id, String skuCode, String productCode, String productName, String categoryName,
                   String specSummary, int packQty, @Schema(description = "当前在售标价，元，未发布为空") BigDecimal salePrice,
                   String imageKey, String unitName, String supplierName) {
        Product(Sku s) {
            this(s, null);
        }

        Product(Sku s, String supplierName) {
            this(Long.toString(s.id()), s.skuCode(), s.productCode(), s.productName(), s.categoryName(),
                    s.specSummary(), s.packQty(), s.salePrice(), s.imageKey(), s.unitName(), supplierName);
        }
    }

    record Destination(String id, String name, String address) {}

    private final SkuDirectory skus;
    private final WarehouseDirectory warehouses;
    private final EvidenceStore evidence;
    private final InventoryProducts products;
    private final StockPlanWorkflow plans;

    SupplyController(SkuDirectory skus, WarehouseDirectory warehouses, EvidenceStore evidence,
                     InventoryProducts products, StockPlanWorkflow plans) {
        this.products = products;
        this.plans = plans;
        this.skus = skus;
        this.warehouses = warehouses;
        this.evidence = evidence;
    }

    @Value("${mall.catalog.image-root:}")
    private String imageRoot;

    @GetMapping("/carriers")
    @PreAuthorize("hasAuthority('warehouseDetail.transfer') or (hasAuthority('arrivals.ship') and hasAuthority('stockPlans.purchase'))")
    @Operation(summary = "启用的承运商名称，可手填其他公司")
    List<String> carriers() {
        return warehouses.carriers();
    }

    @GetMapping(value = "/product-image", produces = {"image/jpeg", "image/png"})
    @PreAuthorize("hasAnyAuthority('stockPlans','arrivals','warehouseDetail')")
    @Operation(summary = "读取商品画廊已登记的封面，未挂载图片目录或对象不存在返回 404")
    ResponseEntity<byte[]> image(@RequestAttribute Actor actor, @RequestParam String key) {
        // 商品键不是 URL。只从独立的只读商品图目录读取，禁止越过根目录和访问任意业务附件。
        if (imageRoot.isBlank() || key.isBlank() || key.length() > 512 || (!skus.hasImage(key) && !plans.hasImage(actor, key))) {
            throw BizException.notFound("商品图片不可用");
        }
        try {
            Path root = Path.of(imageRoot).toRealPath();
            Path candidate = root.resolve(key).normalize();
            if (!candidate.startsWith(root)) {
                throw BizException.notFound("商品图片不可用");
            }
            Path path = candidate.toRealPath();
            if (!path.startsWith(root) || !Files.isRegularFile(path) || Files.size(path) > 8 * 1024 * 1024) {
                throw BizException.notFound("商品图片不可用");
            }
            byte[] bytes = Files.readAllBytes(path);
            return ResponseEntity.ok().header("Cache-Control", "private, no-store")
                    .contentType(MediaType.parseMediaType(checkImage(bytes))).body(bytes);
        } catch (IOException | java.nio.file.InvalidPathException ex) {
            throw BizException.notFound("商品图片不可用");
        }
    }

    @Operation(summary = "查询提报或手工入库可选的有效 SKU")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/skus")
    @PreAuthorize("hasAnyAuthority('stockPlans.submit','warehouseDetail.receive')")
    PageResponse<Product> skus(@RequestAttribute Actor actor, @RequestParam(defaultValue = "") String keyword,
                               @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        var rows = skus.search(keyword.strip(), page, size);
        var items = SupplyAccess.optionalUnits(actor, "warehouseDetail", "warehouseDetail.receive").isEmpty()
                ? rows.items().stream().map(Product::new).toList() : products.describe(rows.items());
        return PageResponse.of(items, rows.total(), page, size);
    }

    @Operation(summary = "编辑时核对当前有效 SKU 和箱规")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/skus/active")
    @PreAuthorize("hasAnyAuthority('stockPlans.submit','warehouseDetail.receive')")
    List<Product> active(@RequestParam List<Long> ids) {
        if (ids.isEmpty() || ids.size() > 100 || ids.stream().anyMatch(java.util.Objects::isNull)) {
            throw BizException.badRequest("请选择 1 至 100 个规格");
        }
        return skus.active(ids).stream().map(Product::new).toList();
    }

    @Operation(summary = "按使用场景选择已授权启用仓库")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/warehouse-options")
    @PreAuthorize("hasAnyAuthority('stockPlans','arrivals','warehouseDetail.transfer')")
    List<Destination> destinations(@RequestAttribute Actor actor, @RequestParam String purpose) {
        Set<Long> units = switch (purpose) {
            case "SUBMIT" -> SupplyAccess.units(actor, "stockPlans", "stockPlans.submit");
            case "PLAN" -> {
                var allowed = new HashSet<Long>();
                for (String action : List.of("stockPlans.submit", "stockPlans.review", "stockPlans.purchase")) {
                    allowed.addAll(SupplyAccess.optionalUnits(actor, "stockPlans", action));
                }
                yield allowed;
            }
            case "ARRIVAL" -> SupplyAccess.units(actor, "arrivals");
            case "TRANSFER" -> SupplyAccess.units(actor, "warehouseDetail", "warehouseDetail.transfer");
            default -> throw BizException.badRequest("仓库用途不正确");
        };
        return warehouses.options(units).stream()
                .map(o -> new Destination(Long.toString(o.id()), o.name(), o.address())).toList();
    }

    @Operation(summary = "上传单张可选 JPG 或 PNG 凭证，限 1 MiB，未绑定时仅本人 24 小时内可用")
    @PostMapping(value = "/evidence", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyAuthority('warehouseDetail.sign','warehouseDetail.transfer','warehouseDetail.shortage','arrivals.ship')")
    Map<String, String> upload(@RequestAttribute Actor actor, @RequestParam MultipartFile file) {
        if (file.isEmpty() || file.getSize() > 1024 * 1024) {
            throw BizException.badRequest("请上传 1 MB 以内的图片");
        }
        try {
            byte[] bytes = file.getBytes();
            String mime = checkImage(bytes);
            return Map.of("key", evidence.upload(actor.access().id(), mime, bytes));
        } catch (IOException ex) {
            throw BizException.badRequest("图片无法解码");
        }
    }

    private String checkImage(byte[] bytes) throws IOException {
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw BizException.badRequest("图片格式无效");
            }
            var reader = readers.next();
            try {
                String type = reader.getFormatName().toLowerCase(java.util.Locale.ROOT);
                reader.setInput(stream);
                if (!Set.of("jpeg", "png").contains(type) || (long) reader.getWidth(0) * reader.getHeight(0) > 16000000) {
                    throw BizException.badRequest("请使用不超过 1600 万像素的 JPG 或 PNG 图片");
                }
                reader.read(0);
                return "image/" + type;
            } finally {
                reader.dispose();
            }
        }
    }

    @Operation(summary = "根据单据授权读取凭证")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping(value = "/evidence/{key}", produces = {"image/jpeg", "image/png"})
    @PreAuthorize("hasAnyAuthority('warehouseDetail','stockPlans.purchase','arrivals')")
    ResponseEntity<byte[]> photo(@RequestAttribute Actor actor, @PathVariable String key) {
        var delivery = new HashSet<>(SupplyAccess.optionalUnits(actor, "arrivals"));
        delivery.addAll(SupplyAccess.optionalUnits(actor, "stockPlans", "stockPlans.purchase"));
        var photo = evidence.read(actor.access().id(), key, delivery, SupplyAccess.optionalUnits(actor, "warehouseDetail"));
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .contentType(MediaType.parseMediaType(photo.mimeType())).body(photo.content());
    }
}
