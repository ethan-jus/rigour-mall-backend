package com.rigour.mall.web.admin;

import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.identity.api.StaffPlatform.*;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin/v1")
class SystemController {
    record PasswordRequest(@NotBlank String oldPassword, @NotBlank String newPassword) {}

    record ResetRequest(@Min(1) long version, @NotBlank String password) {}

    record StatusRequest(@Min(1) long version, boolean enabled) {}

    record UnitRequest(@NotBlank String name, @NotBlank String kind) {}

    private final StaffPlatform staff;
    private final WarehouseDirectory warehouses;
    private final SystemDictionaries dictionaries;

    SystemController(StaffPlatform staff, WarehouseDirectory warehouses, SystemDictionaries dictionaries) {
        this.staff = staff;
        this.dictionaries = dictionaries;
        this.warehouses = warehouses;
    }

    @Operation(summary = "查询当前账号信息及菜单", tags = "个人账号")
    @GetMapping("/session/me")
    SessionView me(@RequestAttribute Actor actor) {
        return staff.session(actor.access(), warehouses.mappedUnits(true));
    }

    @Operation(summary = "修改本人登录密码", tags = "个人账号")
    @PostMapping("/session/password")
    @PreAuthorize("hasAuthority('password.change')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void password(
            @RequestAttribute Actor actor,
            @Valid @RequestBody PasswordRequest body) {
        staff.password(actor, body.oldPassword(), body.newPassword());
    }

    @Operation(summary = "分页查询系统账号", tags = "系统账号管理")
    @GetMapping("/system/accounts")
    @PreAuthorize("hasAuthority('accounts')")
    Page<Account> accounts(
            @RequestAttribute Actor actor,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "") String role,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return staff.accounts(actor.access(), "accounts", keyword, role, enabled, page, size);
    }

    @Operation(summary = "查询账号统计", tags = "系统账号管理")
    @GetMapping("/system/accounts/summary")
    @PreAuthorize("hasAuthority('accounts')")
    AccountSummary accountSummary(@RequestAttribute Actor actor) {
        return staff.accountSummary(actor.access());
    }

    @Operation(summary = "导出筛选后的系统账号", tags = "系统账号管理")
    @GetMapping("/system/accounts/export")
    @PreAuthorize("hasAuthority('accounts.export')")
    void exportAccounts(
            @RequestAttribute Actor actor,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "") String role,
            @RequestParam(required = false) Boolean enabled,
            HttpServletResponse response)
            throws IOException {
        var statuses = dictionaries.accountStatusLabels();
        var csv =
                new CsvExport(
                        response,
                        "staff-accounts.csv",
                        "姓名",
                        "登录账号",
                        "角色",
                        "所属部门 / 仓库",
                        "手机号",
                        "最后登录（北京时间）",
                        "创建时间（北京时间）",
                        "状态");
        int index = 1;
        Page<Account> page;
        do {
            page =
                    staff.accounts(
                            actor.access(), "accounts.export", keyword, role, enabled, index, 100);
            for (var account : page.items()) {
                String status = account.enabled() ? "ENABLED" : "DISABLED";
                csv.row(
                        account.name(),
                        account.username(),
                        account.roles().stream()
                                .map(RoleRef::name)
                                .collect(Collectors.joining("、")),
                        account.units().stream().map(Unit::name).collect(Collectors.joining("、")),
                        account.phone(),
                        CsvExport.time(account.lastLogin()),
                        CsvExport.time(account.createdAt()),
                        statuses.getOrDefault(status, status));
            }
            index++;
        } while ((long) (index - 1) * 100 < page.total());
        staff.record(actor, "账号管理", "导出账号列表", page.total() + " 条", true);
    }

    @Operation(summary = "查询系统账号详情", tags = "系统账号管理")
    @GetMapping("/system/accounts/{id}")
    @PreAuthorize("hasAuthority('accounts')")
    Account account(@RequestAttribute Actor actor, @PathVariable long id) {
        return staff.account(actor.access(), id);
    }

    @Operation(summary = "查询账号可选角色和组织", tags = "系统账号管理")
    @GetMapping("/system/account-options")
    @PreAuthorize("hasAuthority('accounts')")
    Options options(@RequestAttribute Actor actor) {
        return staff.options(actor.access());
    }

    @Operation(summary = "新增系统账号", tags = "系统账号管理")
    @PostMapping("/system/accounts")
    @PreAuthorize("hasAuthority('accounts.create')")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Long> create(@RequestAttribute Actor actor, @RequestBody AccountInput input) {
        return Map.of("id", staff.createAccount(actor, input));
    }

    @Operation(summary = "编辑系统账号", tags = "系统账号管理")
    @PutMapping("/system/accounts/{id}")
    @PreAuthorize("hasAuthority('accounts.edit')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void account(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @RequestBody AccountInput input) {
        staff.editAccount(actor, id, input);
    }

    @Operation(summary = "启用或停用系统账号", tags = "系统账号管理")
    @PutMapping("/system/accounts/{id}/status")
    @PreAuthorize("hasAuthority('accounts.status')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void status(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody StatusRequest input) {
        staff.accountStatus(actor, id, input.version(), input.enabled());
    }

    @Operation(summary = "重置账号登录密码", tags = "系统账号管理")
    @PutMapping("/system/accounts/{id}/password")
    @PreAuthorize("hasAuthority('accounts.reset')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(
            @RequestAttribute Actor actor,
            @PathVariable long id,
            @Valid @RequestBody ResetRequest input) {
        staff.resetPassword(actor, id, input.version(), input.password());
    }

    @Operation(summary = "删除系统账号", tags = "系统账号管理")
    @DeleteMapping("/system/accounts/{id}")
    @PreAuthorize("hasAuthority('accounts.delete')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeAccount(
            @RequestAttribute Actor actor, @PathVariable long id, @RequestParam long version) {
        staff.deleteAccount(actor, id, version);
    }

    @Operation(summary = "新增部门或仓库", tags = "系统账号管理")
    @PostMapping("/system/units")
    @PreAuthorize("hasAuthority('accounts.units')")
    @ResponseStatus(HttpStatus.CREATED)
    Unit unit(@RequestAttribute Actor actor, @Valid @RequestBody UnitRequest input) {
        return staff.createUnit(actor, input.name(), input.kind());
    }

    @Operation(summary = "查询授权仓库列表", tags = "系统账号管理")
    @GetMapping("/system/warehouses")
    @PreAuthorize("hasAuthority('warehouses')")
    List<Unit> warehouses(@RequestAttribute Actor actor) {
        return staff.warehouses(actor.access(), "warehouses");
    }

    @Operation(summary = "查询授权仓库详情", tags = "系统账号管理")
    @GetMapping("/system/warehouses/{id}")
    @PreAuthorize("hasAuthority('warehouseDetail')")
    Unit warehouse(@RequestAttribute Actor actor, @PathVariable long id) {
        return staff.warehouse(actor.access(), id);
    }

    @Operation(summary = "查询角色与权限列表", tags = "角色权限配置")
    @GetMapping("/system/roles")
    @PreAuthorize("hasAuthority('roles')")
    List<Role> roles(@RequestAttribute Actor actor) {
        return staff.roles(actor.access());
    }

    @Operation(summary = "新增角色", tags = "角色权限配置")
    @PostMapping("/system/roles")
    @PreAuthorize("hasAuthority('roles.create')")
    @ResponseStatus(HttpStatus.CREATED)
    RoleRef role(@RequestAttribute Actor actor, @RequestBody RoleInput input) {
        return staff.saveRole(actor, null, input);
    }

    @Operation(summary = "编辑角色及权限", tags = "角色权限配置")
    @PutMapping("/system/roles/{code}")
    @PreAuthorize("hasAuthority('roles.edit')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void role(
            @RequestAttribute Actor actor,
            @PathVariable String code,
            @RequestBody RoleInput input) {
        staff.saveRole(actor, code, input);
    }

    @Operation(summary = "删除角色", tags = "角色权限配置")
    @DeleteMapping("/system/roles/{code}")
    @PreAuthorize("hasAuthority('roles.delete')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteRole(
            @RequestAttribute Actor actor, @PathVariable String code, @RequestParam long version) {
        staff.deleteRole(actor, code, version);
    }

    @Operation(summary = "查询菜单及权限目录", tags = "菜单管理")
    @GetMapping("/system/menu-catalog")
    @PreAuthorize("hasAnyAuthority('roles','menus')")
    MenuCatalog catalog(@RequestAttribute Actor actor) {
        return staff.catalog(actor.access());
    }

    @Operation(summary = "新增菜单", tags = "菜单管理")
    @PostMapping("/system/menus")
    @PreAuthorize("hasAuthority('menus.create')")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Long> menu(@RequestAttribute Actor actor, @RequestBody MenuInput input) {
        return Map.of("id", staff.saveMenu(actor, null, input));
    }

    @Operation(summary = "编辑菜单", tags = "菜单管理")
    @PutMapping("/system/menus/{id}")
    @PreAuthorize("hasAuthority('menus.edit')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void menu(
            @RequestAttribute Actor actor, @PathVariable long id, @RequestBody MenuInput input) {
        staff.saveMenu(actor, id, input);
    }

    @Operation(summary = "删除菜单", tags = "菜单管理")
    @DeleteMapping("/system/menus/{id}")
    @PreAuthorize("hasAuthority('menus.delete')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeMenu(
            @RequestAttribute Actor actor, @PathVariable long id, @RequestParam long version) {
        staff.deleteMenu(actor, id, version);
    }
}
