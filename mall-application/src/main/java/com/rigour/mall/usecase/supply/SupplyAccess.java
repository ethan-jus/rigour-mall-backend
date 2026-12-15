package com.rigour.mall.usecase.supply;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import java.util.HashSet;
import java.util.Set;

/** 权限按操作取交集，永不把部门编号或业务仓编号当成仓库授权单元。 */
public final class SupplyAccess {
    private SupplyAccess() {}

    public static Set<Long> units(Actor actor, String... permissions) {
        var access = actor.access();
        var allowed = new HashSet<>(access.enabledWarehouseUnits());
        for (String permission : permissions) {
            Scope scope = access.scope(permission);
            if (scope == Scope.SELF) {
                return Set.of();
            }
            if (scope == Scope.UNIT) {
                allowed.retainAll(access.units());
            }
        }
        return Set.copyOf(allowed);
    }

    public static Set<Long> optionalUnits(Actor actor, String... permissions) {
        for (String code : permissions) {
            if (!actor.access().permissions().containsKey(code)) {
                return Set.of();
            }
        }
        return units(actor, permissions);
    }
}
