package com.rigour.mall.usecase.trade;

import com.rigour.mall.supply.api.OrderFulfillment;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import static org.assertj.core.api.Assertions.assertThat;

class OrderFulfillmentQueryTest {
    @Test
    void missingWarehouseDoesNotClaimTheOrderHasNotStarted() {
        var beans = new DefaultListableBeanFactory();
        var query = new OrderFulfillmentQuery(beans.getBeanProvider(OrderFulfillment.class));
        assertThat(query.read("HISTORY", 1L, List.of())).isNull();
    }
}
