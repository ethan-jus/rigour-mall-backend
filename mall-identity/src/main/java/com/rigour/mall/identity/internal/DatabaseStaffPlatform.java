package com.rigour.mall.identity.internal;

import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.StaffPlatform;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
class DatabaseStaffPlatform implements StaffPlatform {
    private static final String RENAME_LOGIN = "修改登录账号";
    private static final String ROOT = "SUPER_ADMIN";
    private final IdentityMapper db;
    private final NavigationMapper nav;
    private final AuditMapper audit;
    private final PasswordEncoder encoder;
    private final IdGenerator idGenerator;

    DatabaseStaffPlatform(
            IdentityMapper db,
            NavigationMapper nav,
            AuditMapper audit,
            PasswordEncoder encoder,
            IdGenerator idGenerator) {
        this.db = db;
        this.nav = nav;
        this.audit = audit;
        this.encoder = encoder;
        this.idGenerator = idGenerator;
    }

    private NavigationTree tree() {
        return new NavigationTree(nav.menus(), nav.capabilities());
    }

    private static String text(String value, int max, String field) {
        if (value == null || value.isBlank() || value.strip().length() > max)
            throw new Problem(400, "请检查" + field);
        return value.strip();
    }

    private static long version(Long value, boolean creating) {
        if (creating) return 0;
        if (value == null || value < 1) throw new Problem(400, "请提供记录版本");
        return value;
    }

    private static void changed(int count) {
        if (count != 1) throw new Problem(409, "记录已被其他同事修改，请刷新后重试");
    }

    private static String statusOf(Boolean enabled) {
        if (enabled == null) return null;
        return enabled ? "ENABLED" : "DISABLED";
    }

    private String hash(String value) {
        if (value == null
                || value.length() < 8
                || value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            throw new Problem(400, "密码至少 8 个字符，UTF-8 长度不能超过 72 字节");
        return encoder.encode(value);
    }

    private String staffPassword(String value) {
        if (value == null
                || value.length() < 8
                || value.length() > 20
                || !value.matches("(?s).*[A-Za-z].*")
                || !value.matches("(?s).*[0-9].*")) throw new Problem(400, "员工密码须为 8–20 位，包含字母与数字");
        return hash(value);
    }

    private static String loginName(String value) {
        String login = text(value, 80, "登录账号").toLowerCase(Locale.ROOT);
        if (!login.matches("[a-z0-9][a-z0-9_.@+-]{1,79}"))
            throw new Problem(400, "账号须为 2–80 位字母、数字或邮箱字符");
        return login;
    }

    private void checkLoginAvailable(String login) {
        if (db.loginTaken(login, RENAME_LOGIN)) throw new Problem(409, "该登录账号已使用，请更换");
    }

    private static void pageBounds(int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw new Problem(400, "分页参数无效");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new Problem(403, message);
    }

    private Actor writer(Actor actor, String permission) {
        db.lockAdministration();
        Access live = access(actor.access().username());
        require(live != null && live.id() == actor.access().id() && live.epoch() == actor.access().epoch(), "会话已失效");
        live.scope(permission);
        return new Actor(live, actor.ip());
    }

    private static void global(Access access, String permission) {
        require(access.scope(permission) == Scope.ALL, "此项全局配置需要全部数据范围");
    }

    @Override
    public void bootstrap(String login, String password) {
        db.lockAdministration();
        if (db.countAllAccounts() != 0) return;
        long id = idGenerator.nextId();
        db.insertAccount(id, loginName(login), "系统管理员", null, hash(password), "ENABLED", null);
        db.bindRole(id, ROOT, null);
        Long hqId = db.unitIdByCode("HQ");
        if (hqId != null) {
            db.bindUnit(id, hqId, null);
        }
    }

    @Override
    public Credentials credentials(String username) {
        return db.credentials(username);
    }

    @Override
    public Access access(String username) {
        var login = db.credentials(username);
        if (login == null || !login.enabled()) return null;
        var row = db.account(login.id());
        if (row == null) return null;
        var roles = db.activeRoles(row.id());
        boolean root = roles.stream().anyMatch(r -> ROOT.equals(r.code()));
        var permissions =
                tree().permissions(root, root ? List.of() : nav.effectiveGrants(row.id()));
        return new Access(
                row.id(),
                row.username(),
                row.name(),
                login.epoch(),
                root,
                roles,
                Set.copyOf(db.unitIds(row.id())),
                Set.copyOf(db.enabledWarehouseUnits()),
                Map.copyOf(permissions));
    }

    @Override
    public SessionView session(Access access, Set<Long> mappedUnits) {
        List<Unit> units =
                access.permissions().containsKey("warehouseDetail")
                        ? warehouses(access, "warehouseDetail").stream()
                                .filter(unit -> mappedUnits.contains(unit.id())).toList()
                        : List.of();
        return new SessionView(
                access.username(),
                access.name(),
                access.roles(),
                access.permissions(),
                tree().links(access, units));
    }

    @Override
    public void loginResult(String username, String ip, boolean success) {
        username = username == null ? "" : username.substring(0, Math.min(80, username.length()));
        if (success) db.loginSuccess(username);
        else db.loginFailure(username);
        var login = db.credentials(username);
        Long actorId = login == null ? null : login.id();
        String roleNames =
                actorId == null
                        ? ""
                        : db.activeRoles(actorId).stream()
                                .map(RoleRef::name)
                                .collect(Collectors.joining("、"));
        long auditId = idGenerator.nextId();
        audit.insert(
                auditId,
                actorId,
                username,
                roleNames,
                "登录安全",
                "员工登录",
                "",
                success ? "SUCCESS" : "FAILURE",
                ip,
                null);
        if (actorId != null) audit.snapshotUnits(auditId, actorId);
    }

    @Override
    public void record(Actor actor, String area, String action, String target, boolean success) {
        record(actor, area, action, target, success, null);
    }

    private void record(
            Actor actor,
            String area,
            String action,
            String target,
            boolean success,
            String details) {
        var a = actor.access();
        long auditId = idGenerator.nextId();
        audit.insert(
                auditId,
                a.id(),
                a.name(),
                a.roles().stream().map(RoleRef::name).collect(Collectors.joining("、")),
                area,
                action,
                target.substring(0, Math.min(target.length(), 180)),
                success ? "SUCCESS" : "FAILURE",
                actor.ip(),
                details);
        audit.snapshotUnits(auditId, a.id());
    }

    @Override
    public void password(Actor actor, String oldPassword, String newPassword) {
        actor = writer(actor, "password.change");
        var a = actor.access();
        var c = db.credentials(a.username());
        if (oldPassword == null || !encoder.matches(oldPassword, c.passwordHash()))
            throw new Problem(400, "原密码有误");
        if (oldPassword.equals(newPassword)) throw new Problem(400, "新密码应与原密码不同");
        changed(db.password(a.id(), db.account(a.id()).version(), staffPassword(newPassword), a.id()));
        record(actor, "登录安全", "修改本人密码", a.username(), true);
    }

    private static boolean inScope(
            Access access, Scope scope, long owner, Collection<Long> units) {
        return scope == Scope.ALL
                || access.id() == owner
                || (scope == Scope.UNIT && !Collections.disjoint(access.units(), units));
    }

    private List<Account> enrich(Access access, List<IdentityMapper.AccountRow> rows) {
        if (rows.isEmpty()) return List.of();
        var ids = rows.stream().map(IdentityMapper.AccountRow::id).toList();
        var roles =
                db.memberRoles(ids).stream()
                        .collect(
                                Collectors.groupingBy(
                                        IdentityMapper.MemberRole::accountId,
                                        Collectors.mapping(
                                                r -> new RoleRef(r.code(), r.name()),
                                                Collectors.toList())));
        var units =
                db.memberUnits(ids).stream()
                        .collect(
                                Collectors.groupingBy(
                                        IdentityMapper.MemberUnit::accountId,
                                        Collectors.mapping(
                                                u -> new Unit(u.id(), u.code(), u.name(), u.kind()),
                                                Collectors.toList())));
        var policy =
                access.root()
                        ? Map.<String, Role>of()
                        : allRoles().stream()
                                .collect(Collectors.toMap(Role::code, Function.identity()));
        return rows.stream()
                .map(
                        row -> {
                            var assigned = roles.getOrDefault(row.id(), List.of());
                            var orgs = units.getOrDefault(row.id(), List.of());
                            return new Account(
                                    row.id(),
                                    row.username(),
                                    row.name(),
                                    row.phone(),
                                    row.enabled(),
                                    row.version(),
                                    row.lastLogin(),
                                    row.createdAt(),
                                    assigned,
                                    orgs,
                                    accountActions(access, row.id(), assigned, orgs, policy));
                        })
                .toList();
    }

    @Override
    public Page<Account> accounts(
            Access access,
            String permission,
            String keyword,
            String role,
            Boolean enabled,
            int page,
            int size) {
        pageBounds(page, size);
        String scope = access.scope(permission).name();
        String status = statusOf(enabled);
        var rows =
                db.accounts(
                        access.id(), scope, keyword, role, status, size, (long) (page - 1) * size);
        return new Page<>(
                enrich(access, rows),
                db.countAccounts(access.id(), scope, keyword, role, status),
                page,
                size);
    }

    @Override
    public AccountSummary accountSummary(Access a) {
        String scope = a.scope("accounts").name();
        long total = db.countAccounts(a.id(), scope, "", "", null);
        long enabled = db.countAccounts(a.id(), scope, "", "", "ENABLED");
        return new AccountSummary(
                total,
                enabled,
                total - enabled,
                allRoles().stream().filter(r -> delegable(a, r)).count());
    }

    @Override
    public AuditSummary auditSummary(Access a) {
        return audit.summary(
                a.id(), a.scope("logs").name(), new AuditQuery("", "", "", null, 1, 20));
    }

    private Account target(Access a, String permission, long id) {
        Scope scope = a.scope(permission);
        var row = db.account(id);
        if (row == null || !inScope(a, scope, id, db.unitIds(id)))
            throw new Problem(404, "账号不存在或不在授权范围内");
        return enrich(a, List.of(row)).getFirst();
    }

    @Override
    public Account account(Access a, long id) {
        return target(a, "accounts", id);
    }

    private List<Role> allRoles() {
        var byRole =
                db.grants().stream()
                        .collect(
                                Collectors.groupingBy(
                                        IdentityMapper.RoleGrant::roleCode,
                                        Collectors.mapping(
                                                g -> new Grant(g.code(), g.scope()),
                                                Collectors.toList())));
        return db.roles().stream()
                .map(
                        r ->
                                new Role(
                                        r.code(),
                                        r.name(),
                                        r.builtin(),
                                        r.enabled(),
                                        r.version(),
                                        byRole.getOrDefault(r.code(), List.of()),
                                        r.description()))
                .toList();
    }

    private static boolean delegable(Access a, Role role) {
        if (a.root()) return true;
        if (ROOT.equals(role.code())) return false;
        return role.grants().stream()
                .allMatch(
                        g ->
                                a.permissions().containsKey(g.code())
                                        && a.permissions().get(g.code()).ordinal()
                                                >= g.scope().ordinal());
    }

    private void checkAssignments(Access a, AccountInput p, String permission, long targetId) {
        if (p.roles() == null || p.roles().isEmpty() || p.units() == null)
            throw new Problem(400, "请指定角色及所属范围");
        var roles = allRoles().stream().collect(Collectors.toMap(Role::code, Function.identity()));
        for (String code : p.roles()) {
            var role = roles.get(code);
            if (role == null || !role.enabled()) throw new Problem(400, "包含无效或已停用的角色");
            require(delegable(a, role), "不能分配超过自身授权的角色");
        }
        var known = db.units().stream().map(Unit::id).collect(Collectors.toSet());
        if (!known.containsAll(p.units())) throw new Problem(400, "包含无效部门或仓库");
        require(inScope(a, a.scope(permission), targetId, p.units()), "该账号超出可管理的数据范围");
        if (!a.root()
                && (a.scope(permission) != Scope.ALL
                        || p.roles().stream()
                                .map(roles::get)
                                .flatMap(r -> r.grants().stream())
                                .anyMatch(
                                        g ->
                                                g.scope() == Scope.UNIT
                                                        && a.scope(g.code()) != Scope.ALL)))
            require(a.units().containsAll(p.units()), "不能向其他组织转授权");
    }

    private void bind(long id, AccountInput p, Account previous, long operatorId) {
        if (previous == null || !p.roles().equals(previous.roles().stream().map(RoleRef::code).collect(Collectors.toSet()))) {
            if (previous != null) db.clearRoles(id);
            p.roles().forEach(r -> db.bindRole(id, r, operatorId));
        }
        if (previous == null || !p.units().equals(previous.units().stream().map(Unit::id).collect(Collectors.toSet()))) {
            if (previous != null) db.clearUnits(id);
            p.units().forEach(u -> db.bindUnit(id, u, operatorId));
        }
    }

    private static String phone(String phone) {
        if (phone == null || phone.isBlank()) return null;
        if (!phone.matches("[+0-9 ()-]{5,24}")) throw new Problem(400, "联系电话格式不正确");
        return phone.strip();
    }

    @Override
    public long createAccount(Actor actor, AccountInput p) {
        actor = writer(actor, "accounts.create");
        long id = idGenerator.nextId();
        checkAssignments(actor.access(), p, "accounts.create", id);
        boolean enabled = !Boolean.FALSE.equals(p.enabled());
        if (!enabled)
            require(canManageScope(actor.access(), "accounts.status", p.units()),
                    "没有在该范围内停用账号的权限");
        String login = loginName(p.username());
        checkLoginAvailable(login);
        db.insertAccount(
                id,
                login,
                text(p.name(), 80, "姓名"),
                phone(p.phone()),
                staffPassword(p.password()),
                statusOf(enabled),
                actor.access().id());
        bind(id, p, null, actor.access().id());
        record(actor, "账号管理", "新增员工账号", p.username(), true, "初始状态 " + statusOf(enabled));
        return id;
    }

    private static boolean canManageScope(Access access, String action, Collection<Long> units) {
        Scope scope = access.permissions().get(action);
        return scope == Scope.ALL
                || scope == Scope.UNIT && !units.isEmpty() && access.units().containsAll(units);
    }

    private Set<String> accountActions(
            Access a, long id, List<RoleRef> roles, List<Unit> units, Map<String, Role> policy) {
        if (a.id() == id) return Set.of();
        var unitIds = units.stream().map(Unit::id).toList();
        if (!a.root()) {
            var assigned = roles.stream().map(r -> policy.get(r.code())).toList();
            if (assigned.stream().anyMatch(r -> !delegable(a, r))) return Set.of();
            if (!a.units().containsAll(unitIds)
                    && assigned.stream()
                            .flatMap(r -> r.grants().stream())
                            .anyMatch(
                                    g -> g.scope() == Scope.UNIT && a.scope(g.code()) != Scope.ALL))
                return Set.of();
        }
        var result = new HashSet<String>();
        for (String op :
                List.of("accounts.edit", "accounts.status", "accounts.reset", "accounts.delete")) {
            if (canManageScope(a, op, unitIds)) result.add(op);
        }
        return Set.copyOf(result);
    }

    private Account manageable(Access a, String permission, long id) {
        Account target = target(a, permission, id);
        require(target.actions().contains(permission), "不能管理本人、授权更高或含其他组织的账号");
        return target;
    }

    @Override
    public void editAccount(Actor actor, long id, AccountInput p) {
        actor = writer(actor, "accounts.edit");
        var target = manageable(actor.access(), "accounts.edit", id);
        checkAssignments(actor.access(), p, "accounts.edit", id);
        String login = p.username() == null ? target.username() : loginName(p.username());
        boolean rename = !login.equals(target.username());
        if (rename) checkLoginAvailable(login);
        boolean changeStatus = p.enabled() != null && p.enabled() != target.enabled();
        if (changeStatus)
            require(target.actions().contains("accounts.status")
                            && canManageScope(actor.access(), "accounts.status", p.units()),
                    "没有在该范围内启停账号的权限");
        changed(
                db.editAccount(
                        id,
                        version(p.version(), false),
                        text(p.name(), 80, "姓名"),
                        phone(p.phone()),
                        rename ? login : null,
                        changeStatus ? statusOf(p.enabled()) : null,
                        actor.access().id()));
        bind(id, p, target, actor.access().id());
        record(
                actor,
                "账号管理",
                rename ? RENAME_LOGIN : "编辑账号与授权",
                target.username(),
                true,
                (rename ? "登录账号 " + target.username() + " → " + login + "\n" : "")
                        + (changeStatus ? "状态 " + statusOf(target.enabled()) + " → " + statusOf(p.enabled()) + "\n" : "")
                        + "原角色 "
                        + target.roles().stream().map(RoleRef::code).toList()
                        + "，原组织 "
                        + target.units().stream().map(Unit::name).toList()
                        + "\n现角色 "
                        + p.roles()
                        + "，现组织 "
                        + db.units().stream()
                                .filter(u -> p.units().contains(u.id()))
                                .map(Unit::name)
                                .toList());
    }

    @Override
    public void accountStatus(Actor actor, long id, long version, boolean enabled) {
        actor = writer(actor, "accounts.status");
        var target = manageable(actor.access(), "accounts.status", id);
        changed(db.status(id, version, enabled ? "ENABLED" : "DISABLED", actor.access().id()));
        record(actor, "账号管理", enabled ? "启用账号" : "停用账号", target.username(), true);
    }

    @Override
    public void resetPassword(Actor actor, long id, long version, String password) {
        actor = writer(actor, "accounts.reset");
        var target = manageable(actor.access(), "accounts.reset", id);
        changed(db.password(id, version, staffPassword(password), actor.access().id()));
        record(actor, "账号管理", "重置密码", target.username(), true);
    }

    @Override
    public void deleteAccount(Actor actor, long id, long version) {
        actor = writer(actor, "accounts.delete");
        var target = manageable(actor.access(), "accounts.delete", id);
        changed(db.deleteAccount(id, version, actor.access().id()));
        db.clearRoles(id);
        db.clearUnits(id);
        record(actor, "账号管理", "删除账号", target.username(), true);
    }

    @Override
    public Options options(Access a) {
        a.scope("accounts");
        var roles =
                allRoles().stream()
                        .filter(r -> r.enabled() && delegable(a, r))
                        .map(r -> new RoleRef(r.code(), r.name()))
                        .toList();
        boolean all = a.scope("accounts") == Scope.ALL;
        return new Options(
                roles,
                db.visibleRoles(a.id(), a.scope("accounts").name()),
                db.units().stream().filter(u -> all || a.units().contains(u.id())).toList());
    }

    @Override
    public Unit createUnit(Actor actor, String name, String kind) {
        actor = writer(actor, "accounts.units");
        global(actor.access(), "accounts.units");
        if (!Set.of("DEPARTMENT", "WAREHOUSE").contains(kind == null ? "" : kind))
            throw new Problem(400, "无效的组织类型");
        long id = idGenerator.nextId();
        var unit = new Unit(id, "UNIT_" + id, text(name, 80, "组织名称"), kind);
        db.insertStaffUnit(unit, actor.access().id());
        record(actor, "账号管理", "新增授权组织", unit.name(), true);
        return unit;
    }

    @Override
    public long warehouseUnit(Actor actor, Long unitId, String name, boolean creating) {
        String permission = creating ? "warehouses.create" : "warehouses.edit";
        var access = writer(actor, permission).access();
        String title = text(name, 80, "仓库名称");
        if (creating) {
            global(access, permission);
            if (unitId == null) {
                long id = idGenerator.nextId();
                db.insertUnit(new Unit(id, "UNIT_" + id, title, "WAREHOUSE"));
                return id;
            }
        }
        if (unitId == null || !access.enabledWarehouseUnits().contains(unitId)
                || access.scope(permission) != Scope.ALL && !access.units().contains(unitId)) {
            throw new Problem(404, "仓库授权单元不可用");
        }
        changed(db.renameWarehouseUnit(unitId, title));
        return unitId;
    }

    @Override
    public Map<Long, String> displayNames(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return db.displayNames(ids).stream().collect(java.util.stream.Collectors.toMap(
                IdentityMapper.DisplayName::id, IdentityMapper.DisplayName::name));
    }

    @Override
    public List<Unit> warehouses(Access a, String permission) {
        Scope scope = a.scope(permission);
        return db.units().stream()
                .filter(
                        u ->
                                u.kind().equals("WAREHOUSE")
                                        && (scope == Scope.ALL || a.units().contains(u.id())))
                .toList();
    }

    @Override
    public Unit warehouse(Access a, long id) {
        return warehouses(a, "warehouseDetail").stream()
                .filter(u -> u.id() == id)
                .findFirst()
                .orElseThrow(() -> new Problem(404, "仓库不存在或不在授权范围内"));
    }

    @Override
    public List<Role> roles(Access a) {
        global(a, "roles");
        return allRoles();
    }

    private List<Grant> roleGrants(Access access, boolean creating, RoleInput input) {
        if (input.copyFrom() == null || input.copyFrom().isBlank()) {
            if (input.grants() != null) return input.grants();
            if (creating) return List.of();
            throw new Problem(400, "请指定角色授权");
        }
        if (!creating || (input.grants() != null && !input.grants().isEmpty()))
            throw new Problem(400, "仅新增角色时可复制权限，不能同时指定授权");
        var source =
                allRoles().stream()
                        .filter(r -> r.code().equals(input.copyFrom()))
                        .findFirst()
                        .orElseThrow(() -> new Problem(404, "要复制的角色不存在"));
        require(source.enabled() && !ROOT.equals(source.code()) && delegable(access, source),
                "不能复制该角色的权限");
        return source.grants();
    }

    @Override
    public RoleRef saveRole(Actor actor, String code, RoleInput input) {
        String op = code == null ? "roles.create" : "roles.edit";
        actor = writer(actor, op);
        var a = actor.access();
        global(a, op);
        long id = code == null ? idGenerator.nextId() : 0;
        String key = code;
        if (code == null)
            key = input.code() == null || input.code().isBlank()
                    ? "ROLE_" + id
                    : text(input.code(), 64, "角色编码").toUpperCase(Locale.ROOT);
        if (!key.matches("[A-Z][A-Z0-9_]{1,63}")) throw new Problem(400, "角色编码使用大写字母、数字和下划线");
        require(!key.equals(ROOT), "超级管理员的系统恢复权限受保护");
        String name = text(input.name(), 80, "角色名称");
        String description = input.description() == null || input.description().isBlank()
                ? null : text(input.description(), 500, "角色描述");
        var grants = roleGrants(a, code == null, input);
        var newRole =
                new Role(
                        key,
                        name,
                        false,
                        input.enabled(),
                        version(input.version(), code == null),
                        grants,
                        description);
        var defs =
                nav.capabilities().stream()
                        .collect(Collectors.toMap(Capability::code, Function.identity()));
        Map<String, Scope> chosen = new HashMap<>();
        for (Grant g : grants) {
            if (g == null
                    || g.code() == null
                    || g.scope() == null
                    || !defs.containsKey(g.code())
                    || chosen.put(g.code(), g.scope()) != null) throw new Problem(400, "权限项无效或重复");
            String kind = defs.get(g.code()).scopeKind();
            if (kind.equals("GLOBAL") && g.scope() != Scope.ALL
                    || kind.equals("PERSONAL") && g.scope() != Scope.SELF
                    || kind.equals("ASSIGNED") && g.scope() == Scope.SELF)
                throw new Problem(400, "所选数据范围不适用于此权限项");
        }
        for (Grant g : grants) {
            String parent = defs.get(g.code()).pageCode();
            if (parent != null
                    && (!chosen.containsKey(parent)
                            || chosen.get(parent).ordinal() < g.scope().ordinal()))
                throw new Problem(400, "请先勾选所属页面，按钮范围不可大于页面");
        }
        require(delegable(a, newRole), "不能授予超过自身权限或数据范围的授权");
        String previous = "无";
        if (code == null) {
            db.insertRole(id, key, name, input.enabled(), description, a.id());
        } else {
            Role old = checkRoleTarget(a, key);
            previous = describe(old);
            if (old.builtin() && (!old.name().equals(name) || !input.enabled()))
                throw new Problem(400, "内置角色名称和启用状态固定");
            if (!a.root())
                for (Long member : db.members(key))
                    require(
                            a.units().containsAll(db.unitIds(member))
                                    || grants.stream()
                                            .allMatch(g -> a.scope(g.code()) == Scope.ALL),
                            "角色含有其他范围的成员");
            changed(db.editRole(key, name, input.enabled(), input.version(), a.id()));
        }
        db.clearGrants(key);
        for (Grant g : grants) db.grant(key, g.code(), g.scope(), a.id());
        record(
                actor,
                "角色授权",
                code == null ? "新建角色" : "修改角色授权",
                name,
                true,
                "变更前 " + previous + "\n变更后 " + describe(newRole));
        return new RoleRef(key, name);
    }

    private static String describe(Role r) {
        return r.name()
                + " · "
                + (r.enabled() ? "启用" : "停用")
                + " · "
                + r.grants().stream()
                        .map(g -> g.code() + "=" + g.scope())
                        .sorted()
                        .collect(Collectors.joining(", "));
    }

    private Role checkRoleTarget(Access a, String key) {
        var role =
                allRoles().stream()
                        .filter(r -> r.code().equals(key))
                        .findFirst()
                        .orElseThrow(() -> new Problem(404, "角色不存在"));
        require(!ROOT.equals(key) && delegable(a, role), "不能管理此角色");
        require(a.root() || a.roles().stream().noneMatch(r -> r.code().equals(key)), "不能修改自己持有的角色");
        return role;
    }

    @Override
    public void deleteRole(Actor actor, String code, long version) {
        actor = writer(actor, "roles.delete");
        global(actor.access(), "roles.delete");
        var role = checkRoleTarget(actor.access(), code);
        if (role.builtin() || !db.members(code).isEmpty())
            throw new Problem(409, "内置角色或仍分配给员工的角色不能删除");
        db.clearGrants(code);
        changed(db.deleteRole(code, version, actor.access().id()));
        record(actor, "角色授权", "删除自定义角色", role.name(), true);
    }

    @Override
    public MenuCatalog catalog(Access access) {
        if (!access.permissions().containsKey("menus")
                && !access.permissions().containsKey("roles"))
            throw new Problem(403, "没有查看权限配置的权限");
        return new MenuCatalog(nav.menus(), nav.capabilities());
    }

    @Override
    public long saveMenu(Actor actor, Long id, MenuInput p) {
        String op = id == null ? "menus.create" : "menus.edit";
        actor = writer(actor, op);
        global(actor.access(), op);
        var before = nav.menus();
        long key = id == null ? idGenerator.nextId() : id;
        String source = p.sourceType() == null ? "STATIC" : p.sourceType();
        if (!Set.of("STATIC", "WAREHOUSES").contains(source)) throw new Problem(400, "无效菜单来源");
        String icon = p.icon() == null ? "" : p.icon();
        if (!icon.matches("[a-z0-9-]{0,32}")) throw new Problem(400, "图标编码无效");
        var row =
                new Menu(
                        key,
                        p.parentId(),
                        text(p.title(), 80, "菜单名称"),
                        icon,
                        p.permissionCode(),
                        p.path(),
                        p.sortOrder(),
                        p.enabled(),
                        source,
                        version(p.version(), id == null));
        new NavigationTree(before, nav.capabilities()).validate(row);
        if (id == null) nav.insert(row);
        else changed(nav.edit(row));
        checkRecovery();
        record(
                actor,
                "菜单管理",
                id == null ? "新增菜单" : "调整菜单",
                row.title(),
                true,
                "变更前 "
                        + before.stream()
                                .filter(m -> m.id() == key)
                                .findFirst()
                                .map(Object::toString)
                                .orElse("无")
                        + "\n变更后 "
                        + row);
        return key;
    }

    private void checkRecovery() {
        if (!tree().livePages()
                .containsAll(Set.of("overview", "accounts", "roles", "menus", "password")))
            throw new Problem(409, "工作台、账号、角色、菜单和密码管理至少各保留一个有效入口");
    }

    @Override
    public void deleteMenu(Actor actor, long id, long version) {
        actor = writer(actor, "menus.delete");
        global(actor.access(), "menus.delete");
        if (nav.menus().stream().anyMatch(m -> Long.valueOf(id).equals(m.parentId())))
            throw new Problem(409, "请先移走下级菜单");
        changed(nav.delete(id, version));
        checkRecovery();
        record(actor, "菜单管理", "删除菜单", Long.toString(id), true);
    }

    @Override
    public Page<Audit> audits(Access a, String permission, AuditQuery q) {
        pageBounds(q.page(), q.size());
        String scope = a.scope(permission).name();
        return new Page<>(
                audit.list(a.id(), scope, q, q.size(), (long) (q.page() - 1) * q.size()),
                audit.count(a.id(), scope, q),
                q.page(),
                q.size());
    }
}
