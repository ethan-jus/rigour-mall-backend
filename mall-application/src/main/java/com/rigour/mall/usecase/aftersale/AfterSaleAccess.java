package com.rigour.mall.usecase.aftersale;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage.Uploader;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.supply.api.DispatchedGoods.Line;
import com.rigour.mall.usecase.supply.SupplyAccess;
import java.util.Set;

/** 来源由安全链决定。订单全局查看和按仓办理分别授权。 */
public record AfterSaleAccess(Actor actor, Long warehouseId, long id) {
    public static AfterSaleAccess admin(Actor actor, Long warehouseId) {
        return new AfterSaleAccess(actor, warehouseId, actor.access().id());
    }

    public static AfterSaleAccess buyer(long id) {
        return new AfterSaleAccess(null, null, id);
    }

    boolean mini() {
        return actor == null;
    }

    Uploader uploader() {
        return mini() ? Uploader.CUSTOMER : Uploader.STAFF;
    }

    Long employee() {
        return mini() ? null : id;
    }

    boolean global(String permission) {
        return !mini() && actor.access().permissions().get(permission) == Scope.ALL;
    }

    boolean sales(String operation) {
        return !mini() && canReadOrder() && global("orders.afterSale" + operation);
    }

    boolean canReadOrder() {
        return mini() || global("orders") && global("orders.afterSale");
    }

    boolean visible(Line line) {
        return warehouseId == null || line != null && warehouseId == line.warehouseId()
                && warehouse("", line);
    }

    boolean warehouse(String operation, Line line) {
        return line != null && warehouseUnits(operation).contains(line.unitId());
    }

    Set<Long> warehouseUnits(String operation) {
        return mini() ? Set.of() : SupplyAccess.optionalUnits(actor, "warehouseDetail",
                "warehouseDetail.afterSale", "warehouseDetail.afterSale" + operation);
    }

    static BizException missing() {
        return BizException.notFound("找不到订单或售后明细");
    }

    static void require(boolean allowed) {
        if (!allowed) {
            throw BizException.forbidden("没有该售后操作权限");
        }
    }
}
