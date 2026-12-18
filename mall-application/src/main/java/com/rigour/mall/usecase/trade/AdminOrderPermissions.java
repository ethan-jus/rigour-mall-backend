package com.rigour.mall.usecase.trade;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;

/** 后台订单页面与操作授权。 */
public final class AdminOrderPermissions {
    public static final String ORDERS = "orders";
    public static final String AFTER_SALE = "orders.afterSale";
    public static final String EXPORT = "orders.export";
    public static final String DELETE = "orders.delete";
    public static final String ADJUST = "orders.priceAdjust";
    public static final String CASH_RULES = "orders.cashRules";

    private AdminOrderPermissions() {}

    /** 操作需要订单页面及相应权限均为全局数据范围。 */
    public static void require(Actor actor, String action) {
        if (!allowed(actor, ORDERS) || !allowed(actor, action)) {
            throw BizException.forbidden("缺少此后台订单操作的全局权限");
        }
    }

    static boolean allowed(Actor actor, String action) {
        return actor.access().permissions().get(action) == Scope.ALL;
    }
}
