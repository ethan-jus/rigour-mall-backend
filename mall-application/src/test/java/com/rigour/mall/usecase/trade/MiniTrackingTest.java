package com.rigour.mall.usecase.trade;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.supply.api.OrderDeliveryShipment;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class MiniTrackingTest {
    @Test
    void requiresBuyerAndExactCustomerBatchBeforeReadingTrace() {
        var buyers = mock(CheckoutBuyerReads.class);
        var buyer = mock(CheckoutBuyer.class);
        var orders = mock(TradeOrderReads.class);
        var head = mock(OrderHead.class);
        var supply = mock(OrderSupplyReads.class);
        String no = "DD126160017817604097";
        when(buyers.findActiveBuyer(1L)).thenReturn(buyer);
        when(buyer.userNo()).thenReturn("U1");
        when(orders.find(no)).thenReturn(head);
        when(head.orderNo()).thenReturn(no);
        when(head.userNo()).thenReturn("U2");
        var service = new MiniMemberOrders(buyers, null, orders, null, null, null, null, null, supply,
                null, null, null, null, null, null, null, null, null, null, null, null, null, false);
        assertThatThrownBy(() -> service.requireOwnShipment(1, no, "PS1")).isInstanceOf(BizException.class);
        verifyNoInteractions(supply);
        when(head.userNo()).thenReturn("U1");
        when(supply.shipments(no)).thenReturn(List.of(new OrderDeliveryShipment(1, "PS1", "测试仓", "EXPRESS",
                "顺丰", "SF000001", "SHIPPED", null)));
        assertThatThrownBy(() -> service.requireOwnShipment(1, no, "DB1")).isInstanceOf(BizException.class);
        service.requireOwnShipment(1, no, "PS1");
    }
}
