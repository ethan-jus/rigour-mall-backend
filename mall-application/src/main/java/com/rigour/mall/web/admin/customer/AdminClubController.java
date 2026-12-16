package com.rigour.mall.web.admin.customer;

import com.rigour.mall.customer.api.ClubDirectory;
import com.rigour.mall.customer.api.ClubDirectory.AttachmentInput;
import com.rigour.mall.customer.api.ClubDirectory.ClubDetail;
import com.rigour.mall.customer.api.ClubDirectory.ClubFilter;
import com.rigour.mall.customer.api.ClubDirectory.ClubItem;
import com.rigour.mall.customer.api.ClubDirectory.ClubLevelRuleItem;
import com.rigour.mall.customer.api.ClubDirectory.ClubOption;
import com.rigour.mall.customer.api.ClubDirectory.ClubSaveCommand;
import com.rigour.mall.customer.api.ClubDirectory.ClubStatus;
import com.rigour.mall.customer.api.ClubDirectory.ClubSummary;
import com.rigour.mall.customer.api.ClubDirectory.LevelRuleInput;
import com.rigour.mall.customer.api.ClubDirectory.ManagerInput;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.media.ClubLicenseFiles;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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
 * 03 俱乐部列表后台接口。
 */
@Tag(name = "俱乐部列表", description = "俱乐部档案、负责人与店长角色、证照门店照片及等级规则配置")
@RestController
@RequestMapping("/api/admin/v1/customer/clubs")
@PreAuthorize("hasAuthority('clubs')")
public class AdminClubController {
    public record SaveClubRequest(
            Long version,
            @Size(max = 64) String clubCode,
            @Size(max = 64) String coordCode,
            @NotBlank(message = "俱乐部名称不能为空") @Size(max = 128) String name,
            ClubStatus status,
            @Size(max = 32) String levelCode,
            @NotBlank(message = "所在省份不能为空") @Size(max = 12) String provinceCode,
            @NotBlank(message = "所在城市不能为空") @Size(max = 12) String cityCode,
            @NotBlank(message = "所在区县不能为空") @Size(max = 12) String districtCode,
            @NotBlank(message = "俱乐部详细地址不能为空") @Size(max = 255) String detailAddress,
            @NotBlank(message = "负责人姓名不能为空") @Size(max = 80) String ownerName,
            @NotBlank(message = "负责人手机号不能为空") @Size(max = 24) String ownerPhone,
            @Size(max = 128) String invoiceTitle,
            @Size(max = 64) String taxNo,
            @Size(max = 500) String remark,
            List<@NotNull ManagerInput> managers,
            List<@NotNull AttachmentInput> attachments) {}

    public record UpdateClubStatusRequest(
            @NotNull(message = "版本号不能为空") @Min(1) Long version,
            @NotNull(message = "目标状态不能为空") ClubStatus status) {}

    public record SaveLevelRulesRequest(@NotEmpty List<@NotNull LevelRuleInput> rules) {}

    private final ClubDirectory clubs;
    private final StaffPlatform staff;

    private final ClubLicenseFiles licenses;

    public AdminClubController(ClubDirectory clubs, StaffPlatform staff, ClubLicenseFiles licenses) {
        this.licenses = licenses;
        this.clubs = clubs;
        this.staff = staff;
    }

    @Operation(summary = "分页查询俱乐部列表")
    @GetMapping
    public PageResponse<ClubItem> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String levelCode,
            @RequestParam(required = false) Boolean ordered,
            @RequestParam(required = false) String cityCode,
            @RequestParam(required = false) ClubStatus status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return clubs.list(new ClubFilter(keyword, levelCode, ordered, cityCode, status, page, size));
    }

    @Operation(summary = "查询俱乐部统计指标")
    @GetMapping("/summary")
    public ClubSummary summary() {
        return clubs.summary();
    }

    @Operation(summary = "查询启用俱乐部下拉选项（供用户列表等模块联动）")
    @GetMapping("/options")
    @PreAuthorize("hasAnyAuthority('clubs','users','orders')")
    public List<ClubOption> options() {
        return clubs.options();
    }

    @Operation(summary = "查询俱乐部完整详情（含店长、附件、订单、售后与开票记录）")
    @GetMapping("/{id}")
    public ClubDetail detail(@PathVariable long id, @RequestParam(defaultValue = "1") int page) {
        return clubs.get(id, page);
    }

    @Operation(summary = "新增俱乐部档案")
    @PostMapping
    @PreAuthorize("hasAuthority('clubs') and hasAuthority('clubs.create')")
    @ResponseStatus(HttpStatus.CREATED)
    public ClubDetail create(
            @RequestAttribute Actor actor,
            @Valid @RequestBody SaveClubRequest req) {
        if (req.status() == ClubStatus.DISABLED && !actor.access().permissions().containsKey("clubs.status")) {
            throw BizException.forbidden("没有设置俱乐部状态权限");
        }
        licenses.check(actor, null, req.attachments());
        var saved = clubs.create(toCommand(req), actor.access().id());
        staff.record(actor, "俱乐部列表", "新增俱乐部", saved.club().clubCode() + " · " + saved.club().name(), true);
        return saved;
    }

    @Operation(summary = "编辑俱乐部档案")
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('clubs') and hasAuthority('clubs.edit')")
    public ClubDetail update(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody SaveClubRequest req) {
        long version = req.version() == null ? 0L : req.version();
        if (req.status() != null && !actor.access().permissions().containsKey("clubs.status")
                && req.status() != clubs.get(id).club().status()) {
            throw BizException.forbidden("没有调整俱乐部状态权限");
        }
        licenses.check(actor, id, req.attachments());
        var saved = clubs.update(id, version, toCommand(req), actor.access().id());
        staff.record(actor, "俱乐部列表", "编辑俱乐部", saved.club().clubCode() + " · " + saved.club().name(), true);
        return saved;
    }

    @Operation(summary = "启停俱乐部")
    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('clubs') and hasAuthority('clubs.status')")
    public ClubItem updateStatus(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody UpdateClubStatusRequest req) {
        var saved = clubs.updateStatus(id, req.version(), req.status(), actor.access().id());
        staff.record(
                actor,
                "俱乐部列表",
                req.status() == ClubStatus.ENABLED ? "启用俱乐部" : "停用俱乐部",
                saved.clubCode() + " · " + saved.name(),
                true);
        return saved;
    }

    @Operation(summary = "逻辑删除俱乐部（无历史订单时允许）")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('clubs') and hasAuthority('clubs.delete')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @RequestParam long version) {
        var existing = clubs.get(id).club();
        clubs.delete(id, version, actor.access().id());
        staff.record(actor, "俱乐部列表", "删除俱乐部", existing.clubCode() + " · " + existing.name(), true);
    }

    @Operation(summary = "查询当前生效的俱乐部等级升级规则")
    @GetMapping("/level-rules")
    public List<ClubLevelRuleItem> levelRules() {
        return clubs.levelRules();
    }

    @Operation(summary = "保存俱乐部等级升级规则（C/B/A 门槛与折扣率）")
    @PutMapping("/level-rules")
    @PreAuthorize("hasAuthority('clubs') and hasAuthority('clubs.levelConfig')")
    public List<ClubLevelRuleItem> saveLevelRules(
            @RequestAttribute Actor actor,
            @Valid @RequestBody SaveLevelRulesRequest req) {
        var saved = clubs.saveLevelRules(req.rules(), actor.access().id());
        staff.record(actor, "俱乐部列表", "更新等级配置规则", "更新 " + saved.size() + " 条规则", true);
        return saved;
    }

    private static ClubSaveCommand toCommand(SaveClubRequest req) {
        return new ClubSaveCommand(
                req.clubCode(),
                req.coordCode(),
                req.name(),
                req.status(),
                req.levelCode(),
                req.provinceCode(),
                req.cityCode(),
                req.districtCode(),
                req.detailAddress(),
                req.ownerName(),
                req.ownerPhone(),
                req.invoiceTitle(),
                req.taxNo(),
                req.remark(),
                req.managers(),
                req.attachments());
    }
}
