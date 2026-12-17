package com.rigour.mall.web.admin.supply;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.supply.api.WarehouseDirectory.Filter;
import com.rigour.mall.supply.api.WarehouseDirectory.Form;
import com.rigour.mall.supply.api.WarehouseDirectory.Profile;
import com.rigour.mall.supply.api.WarehouseDirectory.Region;
import com.rigour.mall.supply.api.WarehouseDirectory.Warehouse;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.usecase.supply.SupplyAccess;
import com.rigour.mall.usecase.supply.WarehouseManagement;
import com.rigour.mall.web.admin.CsvExport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "仓库档案与覆盖范围")
@RestController
@RequestMapping("/api/admin/v1/supply/warehouses")
@ApiResponse(responseCode = "404", description = "仓库不可用或超出授权范围")
@ApiResponse(responseCode = "409", description = "版本、编码或绑定冲突")
class WarehouseController {
    record View(@JsonUnwrapped Warehouse warehouse, List<String> coverageCodes, long categoryCount,
                List<String> actions, String creatorName, String updaterName) {}

    @Schema(description = "新建可选绑定未关联的 IAM 仓库单元，编辑须传版本。全国覆盖会清空省市明细。")
    record SaveWarehouse(@Schema(type = "string") @Min(1) Long iamUnitId, @Min(1) Long version,
                         @Size(max = 64) String warehouseCode, @NotBlank @Size(max = 80) String name,
                         @NotBlank @Pattern(regexp = "HQ|REGIONAL") String warehouseType,
                         @NotBlank @Size(max = 80) String ownerName, @NotBlank @Size(max = 24) String contactPhone,
                         @NotBlank String provinceCode, @NotBlank String cityCode, @NotBlank String districtCode,
                         @NotBlank @Size(max = 255) String address,
                         @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal areaM2,
                         LocalDate leaseStart, LocalDate leaseEnd, @NotNull Boolean full,
                         @NotBlank @Pattern(regexp = "ENABLED|DISABLED") String status, @Size(max = 500) String remark,
                         @NotBlank @Pattern(regexp = "ALL|CUSTOM") String coverageMode,
                         @Size(max = 1000) List<@NotBlank String> coverageCodes) {
        Form form() {
            return new Form(warehouseCode, name.strip(), warehouseType, ownerName.strip(), contactPhone.strip(),
                    provinceCode, cityCode, districtCode, address.strip(), areaM2, leaseStart, leaseEnd, full,
                    status, remark, coverageMode, coverageCodes);
        }
    }

    private final WarehouseDirectory warehouses;
    private final WarehouseManagement management;
    private final StaffPlatform staff;

    WarehouseController(WarehouseDirectory warehouses, WarehouseManagement management, StaffPlatform staff) {
        this.warehouses = warehouses;
        this.management = management;
        this.staff = staff;
    }

    @Operation(summary = "启用的行政区划", description = "按 parentCode 逐级选择。编码按字符串使用，不设区县的地级市第三级为镇街。")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/regions")
    @PreAuthorize("hasAnyAuthority('warehouses','warehouseDetail')")
    List<Region> regions() {
        return warehouses.regions();
    }

    @Operation(summary = "未建档的仓库授权单元")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/unbound-units")
    @PreAuthorize("hasAuthority('warehouses.create')")
    List<Map<String, String>> unbound(@RequestAttribute Actor actor) {
        var mapped = warehouses.mappedUnits(false);
        return staff.warehouses(actor.access(), "warehouses.create").stream()
                .filter(u -> !mapped.contains(u.id()))
                .map(u -> Map.of("id", Long.toString(u.id()), "name", u.name())).toList();
    }

    @Operation(summary = "授权仓统计")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('warehouses')")
    WarehouseDirectory.Summary summary(@RequestAttribute Actor actor) {
        return warehouses.summary(SupplyAccess.units(actor, "warehouses"));
    }

    @Operation(summary = "按授权范围分页查询包含停用仓的主档",
            description = "warehouseType 区分总部仓和本地仓，hasStock 按可用加占用是否大于零筛选，不含在途。")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping
    @PreAuthorize("hasAuthority('warehouses')")
    PageResponse<View> list(@RequestAttribute Actor actor, @ParameterObject @ModelAttribute Filter filter,
                            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        var rows = warehouses.search(SupplyAccess.units(actor, "warehouses"), filter, page, size);
        var categories = management.categories(rows.items());
        var names = operators(rows.items());
        return PageResponse.of(rows.items().stream().map(p -> view(actor, p, categories, names)).toList(),
                rows.total(), page, size);
    }

    @Operation(summary = "按动态菜单的授权单元 ID 进入启用仓")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/by-unit/{unitId}")
    @PreAuthorize("hasAuthority('warehouseDetail')")
    View detail(@RequestAttribute Actor actor, @PathVariable long unitId) {
        var profile = warehouses.byUnit(SupplyAccess.units(actor, "warehouseDetail"), unitId);
        return view(actor, profile, management.categories(List.of(profile)), operators(List.of(profile)));
    }

    private Map<Long, String> operators(List<Profile> profiles) {
        var ids = profiles.stream()
                .map(Profile::warehouse)
                .flatMap(warehouse -> java.util.stream.Stream.of(warehouse.createdBy(), warehouse.updatedBy()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return staff.displayNames(ids);
    }

    private View view(Actor actor, Profile p, Map<Long, String> categories, Map<Long, String> names) {
        var actions = actor.access().permissions().keySet().stream()
                .filter(code -> code.startsWith("warehouses.") || code.startsWith("warehouseDetail."))
                .filter(code -> SupplyAccess.optionalUnits(actor, code.substring(0, code.indexOf('.')), code)
                        .contains(Long.valueOf(p.warehouse().iamUnitId())))
                .sorted()
                .toList();
        long count = p.stockedSkus().stream()
                .map(categories::get)
                .filter(Objects::nonNull)
                .distinct()
                .count();
        return new View(p.warehouse(), p.coverageCodes(), count, actions,
                p.warehouse().createdBy() == null ? null : names.get(p.warehouse().createdBy()),
                p.warehouse().updatedBy() == null ? null : names.get(p.warehouse().updatedBy()));
    }

    @Operation(summary = "新增业务仓并创建或绑定授权单元")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('warehouses.create')")
    WarehouseManagement.Created create(@RequestAttribute Actor actor, @Valid @RequestBody SaveWarehouse body) {
        return management.save(actor, null, body.iamUnitId(), null, body.form());
    }

    @Operation(summary = "按版本替换仓库档案及覆盖范围，编码和授权映射不变")
    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('warehouses.edit')")
    void edit(@RequestAttribute Actor actor, @PathVariable long id, @Valid @RequestBody SaveWarehouse body) {
        management.save(actor, id, null, body.version(), body.form());
    }

    @Operation(summary = "仅无业务引用的误建仓允许逻辑删除，保留授权单元")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('warehouses.delete')")
    void delete(@RequestAttribute Actor actor, @PathVariable long id, @RequestParam long version) {
        management.delete(actor, id, version);
    }

    @Operation(summary = "按相同筛选导出允许导出的仓库清单")
    @ApiResponse(responseCode = "200", description = "CSV 文件",
            content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")))
    @GetMapping(value = "/export", produces = "text/csv")
    @PreAuthorize("hasAuthority('warehouses.export')")
    void export(@RequestAttribute Actor actor, @ParameterObject @ModelAttribute Filter filter,
                HttpServletResponse response) throws IOException {
        var units = SupplyAccess.units(actor, "warehouses", "warehouses.export");
        var names = regions().stream().collect(Collectors.toMap(Region::code, Region::name));
        var csv = new CsvExport(response, "warehouses.csv", "仓库编码", "仓库名称", "类型", "负责人", "电话",
                "省", "市", "区县", "地址", "覆盖", "状态", "满仓", "面积", "起租日", "到期日", "可用", "占用", "在途", "备注");
        int page = 1;
        PageResponse<Profile> rows;
        do {
            rows = warehouses.search(units, filter, page++, 100);
            for (Profile p : rows.items()) {
                var w = p.warehouse();
                String coverage = "ALL".equals(w.coverageMode()) ? "全国" : p.coverageCodes().stream()
                        .map(c -> names.getOrDefault(c, c)).collect(Collectors.joining("、"));
                csv.row(w.warehouseCode(), w.name(), "HQ".equals(w.warehouseType()) ? "总部仓" : "本地仓",
                        w.ownerName(), w.contactPhone(), names.get(w.provinceCode()), names.get(w.cityCode()),
                        names.get(w.districtCode()), w.address(), coverage, "ENABLED".equals(w.status()) ? "使用中" : "停用",
                        w.full() ? "是" : "否", Objects.toString(w.areaM2(), ""), Objects.toString(w.leaseStart(), ""),
                        Objects.toString(w.leaseEnd(), ""), "" + w.availableQty(), "" + w.reservedQty(),
                        "" + w.inTransitQty(), w.remark());
            }
        } while ((long) rows.page() * rows.size() < rows.total());
        staff.record(actor, "仓库管理", "导出仓库清单", "授权仓库", !response.getWriter().checkError());
    }
}
