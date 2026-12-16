package com.rigour.mall.identity.api;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface StaffPlatform {
    /** 批量解析已授权业务单据中的操作员，仅返回显示名。 */
    Map<Long, String> displayNames(Set<Long> staffIds);

    enum Scope {
        SELF,
        UNIT,
        ALL
    }

    record RoleRef(String code, String name) {}

    record Unit(long id, String code, String name, String kind) {}

    record Grant(String code, Scope scope) {}

    record Capability(
            String code,
            String name,
            String pageCode,
            String viewKey,
            int sortOrder,
            String scopeKind) {}

    record Menu(
            long id,
            Long parentId,
            String title,
            String icon,
            String permissionCode,
            String routePath,
            int sortOrder,
            boolean enabled,
            String sourceType,
            long version) {}

    record Link(
            String id,
            String parentId,
            String title,
            String icon,
            String path,
            String viewKey,
            String permissionCode,
            String resourceId) {}

    record Access(
            long id,
            String username,
            String name,
            long epoch,
            boolean root,
            List<RoleRef> roles,
            Set<Long> units,
            Set<Long> enabledWarehouseUnits,
            Map<String, Scope> permissions) {
        public Scope scope(String code) {
            Scope scope = permissions.get(code);
            if (scope == null) throw new Problem(403, "没有执行此操作的权限");
            return scope;
        }
    }

    record Actor(Access access, String ip) {}

    record SessionView(
            String username,
            String name,
            List<RoleRef> roles,
            Map<String, Scope> permissions,
            List<Link> menus) {}

    record Credentials(
            long id,
            String username,
            String passwordHash,
            long epoch,
            boolean enabled,
            boolean locked) {}

    record Account(
            long id,
            String username,
            String name,
            String phone,
            boolean enabled,
            long version,
            LocalDateTime lastLogin,
            LocalDateTime createdAt,
            List<RoleRef> roles,
            List<Unit> units,
            Set<String> actions) {}

    record AccountInput(
            String username,
            String name,
            String phone,
            String password,
            Set<String> roles,
            Set<Long> units,
            Long version,
            Boolean enabled) {}

    record Role(
            String code,
            String name,
            boolean builtin,
            boolean enabled,
            long version,
            List<Grant> grants,
            String description) {}

    record RoleInput(
            String code,
            String name,
            boolean enabled,
            Long version,
            List<Grant> grants,
            String description,
            String copyFrom) {}

    record MenuInput(
            Long parentId,
            String title,
            String icon,
            String permissionCode,
            String path,
            int sortOrder,
            boolean enabled,
            String sourceType,
            Long version) {}

    record MenuCatalog(List<Menu> menus, List<Capability> capabilities) {}

    record RoleFilter(String code, String name, long accountCount) {}

    record Options(List<RoleRef> roles, List<RoleFilter> filterRoles, List<Unit> units) {}

    record Audit(
            long id,
            String actorName,
            String roles,
            String area,
            String actionName,
            String target,
            String result,
            String ip,
            LocalDateTime occurredAt,
            String details) {}

    record AccountSummary(long total, long enabled, long disabled, long roles) {}

    record AuditSummary(long today, long week, long failures, long actors) {}

    record AuditQuery(
            String keyword, String area, String result, LocalDate date, int page, int size) {}

    record Page<T>(List<T> items, long total, int page, int size) {}

    class Problem extends RuntimeException {
        private final int status;

        public Problem(int status, String message) {
            super(message);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }

    Credentials credentials(String username);

    Access access(String username);

    /** 只为已启用、已映射的业务仓生成单仓路由。 */
    SessionView session(Access access, Set<Long> mappedUnits);

    /** 应在业务仓建档或改名事务中调用，受建仓或本仓编辑权限约束。 */
    long warehouseUnit(Actor actor, Long unitId, String name, boolean creating);

    void bootstrap(String login, String password);

    void loginResult(String username, String ip, boolean success);

    void record(Actor actor, String area, String action, String target, boolean success);

    void password(Actor actor, String oldPassword, String newPassword);

    Page<Account> accounts(
            Access access,
            String permission,
            String keyword,
            String role,
            Boolean enabled,
            int page,
            int size);

    AccountSummary accountSummary(Access access);

    AuditSummary auditSummary(Access access);

    Account account(Access access, long id);

    long createAccount(Actor actor, AccountInput input);

    void editAccount(Actor actor, long id, AccountInput input);

    void accountStatus(Actor actor, long id, long version, boolean enabled);

    void resetPassword(Actor actor, long id, long version, String password);

    void deleteAccount(Actor actor, long id, long version);

    Options options(Access access);

    Unit createUnit(Actor actor, String name, String kind);

    List<Unit> warehouses(Access access, String permission);

    Unit warehouse(Access access, long id);

    List<Role> roles(Access access);

    RoleRef saveRole(Actor actor, String code, RoleInput input);

    void deleteRole(Actor actor, String code, long version);

    MenuCatalog catalog(Access access);

    long saveMenu(Actor actor, Long id, MenuInput input);

    void deleteMenu(Actor actor, long id, long version);

    Page<Audit> audits(Access access, String permission, AuditQuery query);
}
