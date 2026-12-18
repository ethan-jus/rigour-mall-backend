package com.rigour.mall.web.admin.supply;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.dictionary.MasterDataOptions;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.SupplierDirectory;
import com.rigour.mall.supply.api.SupplierDirectory.BankInput;
import com.rigour.mall.supply.api.SupplierDirectory.CertInput;
import com.rigour.mall.supply.api.SupplierDirectory.ContactInput;
import com.rigour.mall.supply.api.SupplierDirectory.CooperationStatus;
import com.rigour.mall.supply.api.SupplierDirectory.OfferInput;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierDetail;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierFilter;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierItem;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierOption;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierSaveCommand;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierSummary;
import com.rigour.mall.usecase.media.SupplierCertificateFiles;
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
 * 04 供应商管理后台接口。
 */
@Tag(name = "供应商管理", description = "供应商档案、联系人、银行账户与资质证照管理")
@RestController
@RequestMapping("/api/admin/v1/supply/suppliers")
@PreAuthorize("hasAuthority('suppliers')")
public class AdminSupplierController {
    public record SaveSupplierRequest(
            Long version,
            @Size(max = 64) String supplierCode,
            @NotBlank(message = "供应商全称不能为空") @Size(max = 128) String name,
            @Size(max = 64) String shortName,
            @Size(max = 32) String supplierType,
            @Size(max = 32) String supplierLevel,
            @Size(max = 64) String industry,
            @Size(max = 80) String mainCategoryName,
            @Size(max = 64) String mainCategoryCode,
            @Size(max = 32) String sourceChannel,
            CooperationStatus cooperationStatus,
            Boolean enabled,
            @Size(max = 64) String creditCode,
            @Size(max = 255) String registeredAddress,
            @Size(max = 12) String provinceCode,
            @Size(max = 12) String cityCode,
            @Size(max = 255) String detailAddress,
            @Size(max = 80) String legalPerson,
            @Size(max = 24) String legalPhone,
            @Size(max = 32) String settlementMode,
            Integer settlementDays,
            @Size(max = 32) String invoiceType,
            @Size(max = 16) String taxRate,
            @Size(max = 32) String deliveryMode,
            Integer leadTimeDays,
            Boolean ndaSigned,
            Boolean qaSigned,
            @Size(max = 500) String remark,
            List<ContactInput> contacts,
            List<@NotNull BankInput> bankAccounts,
            List<CertInput> certificates,
            List<@NotNull OfferInput> offers) {}

    public record UpdateStatusRequest(
            @NotNull(message = "版本号不能为空") @Min(1) Long version,
            @NotNull(message = "启用状态不能为空") Boolean enabled,
            @io.swagger.v3.oas.annotations.media.Schema(hidden = true) CooperationStatus cooperationStatus) {}

    private final SupplierDirectory suppliers;
    private final SupplierCertificateFiles certificates;
    private final StaffPlatform staff;
    private final MasterDataOptions options;

    public AdminSupplierController(SupplierDirectory suppliers, StaffPlatform staff, SupplierCertificateFiles certificates, MasterDataOptions options) {
        this.options = options;
        this.certificates = certificates;
        this.suppliers = suppliers;
        this.staff = staff;
    }

    @Operation(summary = "分页查询供应商列表")
    @GetMapping
    public PageResponse<SupplierItem> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String supplierType,
            @RequestParam(required = false) CooperationStatus cooperationStatus,
            @RequestParam(required = false) String supplierLevel,
            @RequestParam(required = false) String mainCategoryName,
            @RequestParam(required = false) String mainCategoryCode,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return suppliers.list(new SupplierFilter(
                keyword, supplierType, cooperationStatus, supplierLevel, mainCategoryName, mainCategoryCode, enabled, page, size));
    }

    @Operation(summary = "查询供应商统计指标")
    @GetMapping("/summary")
    public SupplierSummary summary() {
        return suppliers.summary();
    }

    @Operation(summary = "查询已启用合作中供应商下拉选项")
    @GetMapping("/options")
    @PreAuthorize("hasAnyAuthority('suppliers','categories','products','onSale')")
    public List<SupplierOption> activeOptions() {
        return suppliers.activeOptions();
    }

    @Operation(summary = "查询供应商完整档案（含联系人、银行账户、资质证照）")
    @GetMapping("/{id}")
    public SupplierDetail detail(@PathVariable long id) {
        return suppliers.get(id);
    }

    @Operation(summary = "新增供应商档案")
    @PostMapping
    @PreAuthorize("hasAuthority('suppliers.create')")
    @ResponseStatus(HttpStatus.CREATED)
    public SupplierDetail create(
            @RequestAttribute Actor actor,
            @Valid @RequestBody SaveSupplierRequest req) {
        if ((Boolean.TRUE.equals(req.enabled()) || req.cooperationStatus() != null && req.cooperationStatus() != CooperationStatus.PENDING_REVIEW)
                && !actor.access().permissions().containsKey("suppliers.status")) {
            throw BizException.forbidden("没有设置供应商状态权限");
        }
        var command = toCommand(req);
        options.supplier(command, null);
        certificates.checkNewFiles(actor, req.certificates(), List.of());
        var saved = suppliers.create(command, actor.access().id());
        staff.record(
                actor,
                "供应商管理",
                "新增供应商",
                saved.supplier().supplierCode() + " · " + saved.supplier().name(),
                true);
        return saved;
    }

    @Operation(summary = "编辑供应商档案")
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('suppliers.edit')")
    public SupplierDetail update(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody SaveSupplierRequest req) {
        long version = req.version() == null ? 0L : req.version();
        var detail = suppliers.get(id);
        var existing = detail.supplier();
        if (existing.version() != version) {
            throw BizException.versionConflict("供应商已被修改，请刷新后重试");
        }
        if ((req.enabled() != null && req.enabled() != existing.enabled()
                || req.cooperationStatus() != null && req.cooperationStatus() != existing.cooperationStatus())
                && !actor.access().permissions().containsKey("suppliers.status")) {
            throw BizException.forbidden("没有调整供应商状态权限");
        }
        var command = toCommand(req);
        options.supplier(command, detail);
        certificates.checkNewFiles(actor, req.certificates(), detail.certificates());
        var saved = suppliers.update(id, version, command, actor.access().id());
        staff.record(
                actor,
                "供应商管理",
                "编辑供应商",
                saved.supplier().supplierCode() + " · " + saved.supplier().name(),
                true);
        return saved;
    }

    @Operation(summary = "仅切换供应商启用状态")
    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('suppliers.status')")
    public SupplierItem updateStatus(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody UpdateStatusRequest req) {
        var saved = suppliers.updateStatus(
                id, req.version(), req.enabled(), actor.access().id());
        staff.record(
                actor,
                "供应商管理",
                Boolean.TRUE.equals(req.enabled()) ? "启用供应商" : "停用供应商",
                saved.supplierCode() + " · " + saved.name(),
                true);
        return saved;
    }

    @Operation(summary = "逻辑删除供应商（无业务引用时允许）")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('suppliers.delete')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @RequestParam long version) {
        var existing = suppliers.get(id).supplier();
        suppliers.delete(id, version, actor.access().id());
        staff.record(
                actor,
                "供应商管理",
                "删除供应商",
                existing.supplierCode() + " · " + existing.name(),
                true);
    }

    private static SupplierSaveCommand toCommand(SaveSupplierRequest req) {
        // 完整表单（包括待审核）必须包含供货明细。兼容未提交明细的基础资料接口。
        if (req.offers() != null) {
            if (req.shortName() == null || req.shortName().isBlank()) throw BizException.badRequest("请填写供应商简称");
            if (req.creditCode() == null || req.creditCode().isBlank()) throw BizException.badRequest("请填写统一社会信用代码");
            if (req.offers().isEmpty()) throw BizException.badRequest("请至少添加 1 条可供应商品");
        }
        return new SupplierSaveCommand(
                req.supplierCode(),
                req.name(),
                req.shortName(),
                req.supplierType(),
                req.supplierLevel(),
                req.industry(),
                req.mainCategoryName(),
                req.mainCategoryCode(),
                req.sourceChannel(),
                req.cooperationStatus(),
                req.enabled(),
                req.creditCode(),
                req.registeredAddress(),
                req.provinceCode(),
                req.cityCode(),
                req.detailAddress(),
                req.legalPerson(),
                req.legalPhone(),
                req.settlementMode(),
                req.settlementDays(),
                req.invoiceType(),
                req.taxRate(),
                req.deliveryMode(),
                req.leadTimeDays(),
                req.ndaSigned(),
                req.qaSigned(),
                req.remark(),
                req.contacts(),
                req.bankAccounts(),
                req.certificates(),
                req.offers());
    }
}
