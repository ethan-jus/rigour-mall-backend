package com.rigour.mall.usecase.supply;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.Logistics;
import com.rigour.mall.supply.api.Logistics.Kind;
import com.rigour.mall.supply.api.Logistics.Parcel;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
import com.rigour.mall.usecase.trade.ManageOrderQueries;
import org.springframework.stereotype.Service;

@Service
public class TrackingAccess {
    private final Logistics tracking;
    private final ManageOrderQueries orders;
    private final StockPlanWorkflow plans;
    private final AfterSaleQueries sales;

    public TrackingAccess(Logistics tracking, ManageOrderQueries orders, StockPlanWorkflow plans,
                          AfterSaleQueries sales) {
        this.tracking = tracking;
        this.orders = orders;
        this.plans = plans;
        this.sales = sales;
    }

    public Parcel admin(Actor actor, Kind kind, String no, String orderNo, Long warehouseId, Long planId,
                        boolean arrivals, long itemId) {
        if (kind == Kind.RETURN_SHIP || kind == Kind.EXCHANGE_SHIP) {
            return afterSale(AfterSaleAccess.admin(actor, warehouseId), orderNo, no, kind, itemId);
        }
        var parcel = new Parcel(kind, no, 0);
        if (kind == Kind.CUSTOMER && orderNo != null) {
            var order = orders.detail(actor, orderNo, null);
            if (order.logistics() != null && order.logistics().legs().stream().anyMatch(l -> no.equals(l.shipmentNo()))) {
                return parcel;
            }
        } else if (kind == Kind.PURCHASE && planId != null) {
            String permission = arrivals ? "arrivals" : "stockPlans";
            if (actor.access().permissions().containsKey(permission) && plans.detail(actor, arrivals, planId)
                    .deliveries().stream().anyMatch(d -> no.equals(d.deliveryNo()))) {
                return parcel;
            }
        } else if (tracking.visibleAtWarehouse(parcel, SupplyAccess.optionalUnits(actor, "warehouseDetail"))) {
            return parcel;
        }
        throw BizException.notFound("物流单据不可见");
    }

    public Parcel afterSale(AfterSaleAccess access, String orderNo, String no, Kind kind, long itemId) {
        if (orderNo == null || (kind != Kind.RETURN_SHIP && kind != Kind.EXCHANGE_SHIP)) {
            throw BizException.badRequest("请选择售后订单和物流方向");
        }
        var detail = sales.detail(access, orderNo, no);
        if (detail.history().stream().noneMatch(e -> kind.name().equals(e.stage()) && e.trackingNo() != null
                && (e.itemId() == null ? 0 : e.itemId()) == itemId)) {
            throw BizException.notFound("售后运单不可见");
        }
        return new Parcel(kind, no, itemId);
    }
}
