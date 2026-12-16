package com.rigour.mall.web.admin.identity;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.UserDirectory;
import com.rigour.mall.identity.api.UserDirectory.UserDetail;
import com.rigour.mall.identity.api.UserDirectory.UserFilter;
import com.rigour.mall.identity.api.UserDirectory.UserItem;
import com.rigour.mall.identity.api.UserDirectory.UserStatus;
import com.rigour.mall.identity.api.UserDirectory.UserSummary;
import com.rigour.mall.identity.api.UserDirectory.UserUpdateCommand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 02 用户列表后台接口。
 */
@Tag(name = "用户列表", description = "小程序自然人用户档案、行为汇总、冻结解冻与导出管理")
@RestController
@RequestMapping("/api/admin/v1/identity/users")
@PreAuthorize("hasAuthority('users')")
public class AdminUserController {
    public record UpdateUserRequest(
            @NotNull(message = "版本号不能为空") @Min(1) Long version,
            @Size(max = 128) String displayName,
            @Size(max = 24) String verifiedPhone,
            Long primaryClubId,
            UserStatus status,
            @Size(max = 500) String remark) {}

    public record UpdateUserStatusRequest(
            @NotNull(message = "版本号不能为空") @Min(1) Long version,
            @NotNull(message = "用户状态不能为空") UserStatus status) {}

    private final UserDirectory users;
    private final StaffPlatform staff;

    private final SystemDictionaries dictionaries;

    public AdminUserController(UserDirectory users, StaffPlatform staff, SystemDictionaries dictionaries) {
        this.dictionaries = dictionaries;
        this.users = users;
        this.staff = staff;
    }

    @Operation(summary = "分页查询用户列表")
    @GetMapping
    public PageResponse<UserItem> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long clubId,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate regStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate regEnd,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return users.list(new UserFilter(keyword, clubId, status, regStart, regEnd, page, size));
    }

    @Operation(summary = "查询用户列表统计指标")
    @GetMapping("/summary")
    public UserSummary summary() {
        return users.summary();
    }

    @Operation(summary = "查询用户完整详情（含浏览、已购订单、账期订单、售后与开票记录）")
    @GetMapping("/{id}")
    public UserDetail detail(@PathVariable long id, @RequestParam(defaultValue = "1") int page) {
        return users.get(id, page);
    }

    @Operation(summary = "编辑用户信息与所属俱乐部")
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('users') and hasAuthority('users.edit')")
    public UserDetail update(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody UpdateUserRequest req) {
        if (req.status() != null && !actor.access().permissions().containsKey("users.status")
                && req.status() != users.get(id).user().status()) {
            throw BizException.forbidden("没有冻结或解冻用户的权限");
        }
        var saved = users.update(
                id,
                req.version(),
                new UserUpdateCommand(req.displayName(), req.verifiedPhone(), req.primaryClubId(), req.status(), req.remark()),
                actor.access().id());
        staff.record(actor, "用户列表", "编辑用户信息", saved.user().userNo() + " · " + safeLabel(saved.user().displayName()), true);
        return saved;
    }

    @Operation(summary = "冻结或恢复用户账号")
    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('users') and hasAuthority('users.status')")
    public UserItem updateStatus(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody UpdateUserStatusRequest req) {
        var saved = users.updateStatus(id, req.version(), req.status(), actor.access().id());
        staff.record(
                actor,
                "用户列表",
                req.status() == UserStatus.FROZEN ? "冻结用户" : "解冻用户",
                saved.userNo() + " · " + safeLabel(saved.displayName()),
                true);
        return saved;
    }

    @Operation(summary = "导出用户列表 CSV（非事务只读导出）")
    @GetMapping(path = "/export", produces = "text/csv;charset=UTF-8")
    @PreAuthorize("hasAuthority('users') and hasAuthority('users.export')")
    public ResponseEntity<byte[]> export(
            @RequestAttribute Actor actor,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long clubId,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate regStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate regEnd) {
        List<UserItem> rows = users.exportAll(new UserFilter(keyword, clubId, status, regStart, regEnd, 1, 5000));
        var statuses = dictionaries.options(List.of("user_status")).get("user_status").stream()
                .collect(java.util.stream.Collectors.toMap(o -> o.code(), o -> o.label()));
        StringBuilder csv = new StringBuilder("\uFEFF");
        csv.append("用户编号,用户名字,手机号,所属俱乐部,浏览商品次数,下单商品总数,已购金额,已购订单数,账期订单数,账期未付金额,售后数量,申请开票数量,状态,注册时间\n");
        for (var u : rows) {
            csv.append(csvCell(u.userNo())).append(',')
                    .append(csvCell(u.displayName())).append(',')
                    .append(csvCell(u.verifiedPhone())).append(',')
                    .append(csvCell(u.clubName())).append(',')
                    .append(u.browseCount()).append(',')
                    .append(u.orderGoodsCount()).append(',')
                    .append(u.paidAmount()).append(',')
                    .append(u.paidOrderCount()).append(',')
                    .append(u.accountOrderCount()).append(',')
                    .append(u.accountUnpaidAmount()).append(',')
                    .append(u.afterSaleCount()).append(',')
                    .append(u.invoiceCount()).append(',')
                    .append(csvCell(statuses.getOrDefault(u.status().name(), u.status().name()))).append(',')
                    .append(csvCell(u.createdAt() == null ? "" : u.createdAt().plusHours(8).toString().replace('T', ' '))).append('\n');
        }
        staff.record(actor, "用户列表", "导出用户数据", "共导出 " + rows.size() + " 条", true);
        byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
        var disposition = ContentDisposition.attachment().filename("用户列表.csv", StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .contentLength(bytes.length)
                .body(bytes);
    }

    private static String safeLabel(String value) {
        return value == null || value.isBlank() ? "未命名用户" : value;
    }

    private static String csvCell(String raw) {
        if (raw == null) return "";
        String value = raw.replace("\"", "\"\"");
        if (!value.isBlank() && "=+-@".indexOf(value.stripLeading().charAt(0)) >= 0) {
            value = "'" + value;
        }
        return "\"" + value + "\"";
    }
}
