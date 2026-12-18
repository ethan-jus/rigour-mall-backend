package com.rigour.mall.web.admin.identity;

import static com.rigour.mall.foundation.tabular.ExportColumns.column;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.foundation.tabular.ExportColumns;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.UserDirectory.UserDetail;
import com.rigour.mall.identity.api.UserDirectory.UserFilter;
import com.rigour.mall.identity.api.UserDirectory.UserItem;
import com.rigour.mall.identity.api.UserDirectory.UserStatus;
import com.rigour.mall.identity.api.UserDirectory.UserSummary;
import com.rigour.mall.identity.api.UserDirectory.UserUpdateCommand;
import com.rigour.mall.identity.api.UserDirectory;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.web.admin.CsvExport;
import com.rigour.mall.web.admin.ExcelExport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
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

    @Operation(summary = "删除后台用户档案，保留小程序身份及历史单据")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('users') and hasAuthority('users.delete')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @RequestParam long version) {
        var removed = users.delete(id, version, actor.access().id());
        staff.record(actor, "用户列表", "删除用户", removed.userNo() + " · " + safeLabel(removed.displayName()), true);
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

    public enum Format {
        csv, xlsx
    }

    @Operation(summary = "按列表条件导出最多 5000 名用户，省略 format 时保持 CSV")
    @ApiResponse(responseCode = "200", description = "下载 UTF-8 CSV 或 XLSX 文件")
    @ApiResponse(responseCode = "400", description = "日期、格式无效或超过导出上限")
    @ApiResponse(responseCode = "403", description = "缺少用户页面或导出权限")
    @GetMapping(path = "/export", produces = {"text/csv;charset=UTF-8", ExcelExport.MIME})
    @PreAuthorize("hasAuthority('users') and hasAuthority('users.export')")
    public void export(
            @Parameter(hidden = true) @RequestAttribute Actor actor, HttpServletResponse response,
            @RequestParam(defaultValue = "csv") Format format,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long clubId,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate regStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate regEnd) throws IOException {
        List<UserItem> rows = users.exportAll(new UserFilter(keyword, clubId, status, regStart, regEnd, 1, 5000));
        var fields = format == Format.xlsx ? USER_LIST_COLUMNS : legacyCsvColumns();
        if (format == Format.xlsx) {
            try (var book = new ExcelExport(fields.headers())) {
                for (var user : rows) {
                    book.row(fields.values(user));
                }
                book.write(response, "users.xlsx");
            }
        } else {
            byte[] bytes = CsvExport.encode(fields, rows);
            var disposition = ContentDisposition.attachment().filename("用户列表.csv", StandardCharsets.UTF_8).build();
            response.setHeader("Content-Disposition", disposition.toString());
            response.setContentType("text/csv;charset=UTF-8");
            response.setContentLength(bytes.length);
            response.getOutputStream().write(bytes);
        }
        staff.record(actor, "用户列表", "导出用户数据", "共导出 " + rows.size() + " 条", true);
    }

    // 02 用户管理的 Excel 与页面业务列同序，序号和操作仅用于页面展示。
    private static final ExportColumns<UserItem> USER_LIST_COLUMNS = new ExportColumns<>(List.of(
            column("用户名字", UserItem::displayName), column("手机号", UserItem::verifiedPhone),
            column("浏览商品", UserItem::browseCount), column("下单商品总数", UserItem::orderGoodsCount),
            column("所属俱乐部", UserItem::clubName), column("已购金额", UserItem::paidAmount),
            column("已购订单数", UserItem::paidOrderCount), column("账期订单数", UserItem::accountOrderCount),
            column("账期未付金额", UserItem::accountUnpaidAmount), column("售后数量", UserItem::afterSaleCount),
            column("申请开票数量", UserItem::invoiceCount)));

    private ExportColumns<UserItem> legacyCsvColumns() {
        var statuses = dictionaries.options(List.of("user_status")).get("user_status").stream()
                .collect(java.util.stream.Collectors.toMap(o -> o.code(), o -> o.label()));
        return new ExportColumns<UserItem>(List.of(
                column("用户编号", UserItem::userNo), column("用户名字", UserItem::displayName),
                column("手机号", UserItem::verifiedPhone), column("所属俱乐部", UserItem::clubName),
                column("浏览商品次数", UserItem::browseCount), column("下单商品总数", UserItem::orderGoodsCount),
                column("已购金额", UserItem::paidAmount), column("已购订单数", UserItem::paidOrderCount),
                column("账期订单数", UserItem::accountOrderCount), column("账期未付金额", UserItem::accountUnpaidAmount),
                column("售后数量", UserItem::afterSaleCount), column("申请开票数量", UserItem::invoiceCount),
                column("状态", u -> statuses.getOrDefault(u.status().name(), u.status().name())),
                column("注册时间", u -> u.createdAt() == null ? "" : u.createdAt().plusHours(8).toString().replace('T', ' '))));
    }

    private static String safeLabel(String value) {
        return value == null || value.isBlank() ? "未命名用户" : value;
    }
}
