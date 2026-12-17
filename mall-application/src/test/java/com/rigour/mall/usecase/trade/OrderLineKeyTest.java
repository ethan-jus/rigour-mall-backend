package com.rigour.mall.usecase.trade;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.supply.api.OrderDeliveryLine;
import org.junit.jupiter.api.Test;

class OrderLineKeyTest {
    @Test
    void separatesSameNumberBySourceEvenAcrossWarehouses() {
        var sale = OrderLineKey.fromDelivery(new OrderDeliveryLine(1, 9L, null, 0, 1));
        var gift = OrderLineKey.fromDelivery(new OrderDeliveryLine(1, null, 9L, 1, 1));
        assertThat(sale).isEqualTo(new OrderLineKey("SALE", 9));
        assertThat(gift).isEqualTo(new OrderLineKey("GIFT", 9)).isNotEqualTo(sale);
        assertThat(OrderLineKey.fromDelivery(new OrderDeliveryLine(2, null, 9L, 1, 2))).isEqualTo(gift);
    }

    @Test
    void requiresOnePositiveIdMatchingAnExplicitSourceType() {
        for (int flag : new int[]{0, 1}) {
            assertThat(OrderLineKey.fromDelivery(new OrderDeliveryLine(1, null, null, flag, 1))).isNull();
            assertThat(OrderLineKey.fromDelivery(new OrderDeliveryLine(1, 9L, 9L, flag, 1))).isNull();
        }
        assertThat(OrderLineKey.fromDelivery(new OrderDeliveryLine(1, 0L, null, 0, 1))).isNull();
        assertThat(OrderLineKey.fromDelivery(new OrderDeliveryLine(1, null, -1L, 1, 1))).isNull();
        assertThat(OrderLineKey.fromDelivery(new OrderDeliveryLine(1, null, 9L, 2, 1))).isNull();
        assertThat(OrderLineKey.fromDelivery(new OrderDeliveryLine(1, 9L, null, 1, 1))).isNull();
        assertThat(OrderLineKey.fromDelivery(new OrderDeliveryLine(1, null, 9L, 0, 1))).isNull();
    }
}
