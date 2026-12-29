package com.rigour.mall.usecase.aftersale;

import com.rigour.mall.aftersale.api.AfterSaleCases.Event;
import com.rigour.mall.supply.api.Logistics;
import com.rigour.mall.trade.api.TradeOrderReads;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
class AfterSaleTracking {
    record Dispatch(Event event, long orderId, String phoneTail) {}

    private final Logistics tracking;
    private final TradeOrderReads orders;

    AfterSaleTracking(Logistics tracking, TradeOrderReads orders) {
        this.tracking = tracking;
        this.orders = orders;
    }

    @EventListener
    void register(Dispatch dispatch) {
        var event = dispatch.event();
        var address = dispatch.phoneTail() == null ? orders.address(dispatch.orderId()) : null;
        var kind = Logistics.Kind.valueOf(event.stage());
        var parcel = new Logistics.Parcel(kind, event.no(), event.itemId() == null ? 0 : event.itemId());
        tracking.register(parcel, kind + ":" + event.no(), event.carrier(), event.trackingNo(),
                address == null ? dispatch.phoneTail() : address.receiverPhone());
    }
}
