package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.StaffPlatform.*;

import java.util.*;

final class NavigationTree {
    private final List<Menu> menus;
    private final Map<Long, Menu> byId = new HashMap<>();
    private final Map<String, Capability> capabilities = new LinkedHashMap<>();

    NavigationTree(List<Menu> menus, List<Capability> definitions) {
        this.menus = menus;
        for (Menu menu : menus) byId.put(menu.id(), menu);
        for (Capability item : definitions) capabilities.put(item.code(), item);
    }

    private boolean live(Menu menu) {
        Set<Long> visited = new HashSet<>();
        while (menu != null) {
            if (!menu.enabled() || !visited.add(menu.id())) return false;
            if (menu.parentId() == null) return true;
            menu = byId.get(menu.parentId());
        }
        return false;
    }

    Set<String> livePages() {
        Set<String> result = new HashSet<>();
        for (Menu row : menus) {
            var feature = capabilities.get(row.permissionCode());
            if (feature != null && feature.viewKey() != null && live(row))
                result.add(feature.code());
        }
        return result;
    }

    Map<String, Scope> permissions(boolean root, List<Grant> grants) {
        Set<String> live = livePages();
        Map<String, Scope> result = new LinkedHashMap<>();
        if (root) {
            for (var feature : capabilities.values())
                if (live.contains(feature.pageCode() == null ? feature.code() : feature.pageCode()))
                    result.put(feature.code(), Scope.ALL);
        } else {
            for (var grant : grants) {
                var feature = capabilities.get(grant.code());
                if (feature != null
                        && live.contains(
                                feature.pageCode() == null ? feature.code() : feature.pageCode()))
                    result.merge(
                            grant.code(),
                            grant.scope(),
                            (a, b) -> a.ordinal() >= b.ordinal() ? a : b);
            }
        }
        // 全员只读仅限台球俱乐部与设备。仍受菜单开关约束，不继承个人记录或导出能力。
        if (live.contains("hawkClubs")) {
            result.put("hawkClubs", Scope.ALL);
        }
        return result;
    }

    List<Link> links(Access access, List<Unit> warehouses) {
        Set<Long> groups = new HashSet<>();
        Map<Long, List<Link>> leaves = new HashMap<>();
        for (Menu row : menus) {
            if (!access.permissions()
                            .containsKey(row.permissionCode() == null ? "" : row.permissionCode())
                    || !live(row)) continue;
            var feature = capabilities.get(row.permissionCode());
            List<Link> items = new ArrayList<>();
            String rowIdStr = Long.toString(row.id());
            String parentIdStr = row.parentId() == null ? null : Long.toString(row.parentId());
            if (row.sourceType().equals("WAREHOUSES")) {
                for (Unit wh : warehouses) {
                    String whIdStr = Long.toString(wh.id());
                    items.add(
                            new Link(
                                    rowIdStr + "/" + whIdStr,
                                    parentIdStr,
                                    wh.name(),
                                    row.icon(),
                                    row.routePath().replace(":warehouseId", whIdStr),
                                    feature.viewKey(),
                                    feature.code(),
                                    whIdStr));
                }
            } else {
                items.add(
                        new Link(
                                rowIdStr,
                                parentIdStr,
                                row.title(),
                                row.icon(),
                                row.routePath(),
                                feature.viewKey(),
                                feature.code(),
                                null));
            }
            if (items.isEmpty()) continue;
            leaves.put(row.id(), items);
            for (Long parent = row.parentId();
                    parent != null && groups.add(parent);
                    parent = byId.get(parent).parentId()) {}
        }
        List<Link> result = new ArrayList<>();
        for (Menu row : menus) {
            if (groups.contains(row.id()))
                result.add(
                        new Link(
                                Long.toString(row.id()),
                                row.parentId() == null ? null : Long.toString(row.parentId()),
                                row.title(),
                                row.icon(),
                                null,
                                null,
                                null,
                                null));
            result.addAll(leaves.getOrDefault(row.id(), List.of()));
        }
        return result;
    }

    void validate(Menu row) {
        if (row.parentId() != null) {
            Menu parent = byId.get(row.parentId());
            if (parent == null || parent.permissionCode() != null)
                throw new Problem(400, "上级必须是有效目录");
            for (Long id = parent.id(); id != null; id = byId.get(id).parentId())
                if (id.equals(row.id())) throw new Problem(400, "菜单目录不能形成循环");
        }
        if (row.permissionCode() == null) {
            if (row.routePath() != null || !row.sourceType().equals("STATIC"))
                throw new Problem(400, "目录无需页面路径");
            return;
        }
        if (menus.stream().anyMatch(m -> Long.valueOf(row.id()).equals(m.parentId())))
            throw new Problem(409, "请先移走下级菜单");
        var feature = capabilities.get(row.permissionCode());
        if (feature == null || feature.pageCode() != null) throw new Problem(400, "请选择已登记的页面");
        if (row.enabled() && feature.viewKey() == null) throw new Problem(400, "该业务页面尚未交付");
        String path = row.routePath();
        boolean warehouse = "WAREHOUSES".equals(row.sourceType());
        if (path == null
                || !path.matches("/[a-z][A-Za-z0-9/-]*(/:warehouseId)?")
                || path.contains("//")
                || path.endsWith("/")
                || path.matches("/(api|actuator|login|connection|403|404|assets|brand)(/.*)?")
                || warehouse != path.endsWith("/:warehouseId")
                || warehouse != row.permissionCode().equals("warehouseDetail"))
            throw new Problem(400, "请填写有效且未占用的业务路径，仓库明细使用 /:warehouseId 结尾");
        for (Menu other : menus) {
            if (other.id() == row.id() || other.routePath() == null) continue;
            if (matches(path, other.routePath()) || matches(other.routePath(), path))
                throw new Problem(409, "路径已被其他菜单占用");
        }
    }

    private boolean matches(String template, String path) {
        return template.equals(path)
                || (template.endsWith("/:warehouseId")
                        && path.matches(
                                java.util.regex.Pattern.quote(
                                                template.substring(
                                                        0, template.lastIndexOf('/') + 1))
                                        + "[^/]+"));
    }
}
