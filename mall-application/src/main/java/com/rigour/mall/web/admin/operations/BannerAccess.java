package com.rigour.mall.web.admin.operations;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import org.springframework.stereotype.Component;

/** 首页为全局资源，不能仅凭动作权限或局部数据范围跨越页面授权。 */
@Component
public class BannerAccess {
    public boolean allowed(Actor actor, String... actions) {
        var grants = actor.access().permissions();
        if (grants.get("banners") != Scope.ALL) {
            return false;
        }
        for (String action : actions) {
            if (grants.get("banners." + action) == Scope.ALL) {
                return true;
            }
        }
        return actions.length == 0;
    }
}
