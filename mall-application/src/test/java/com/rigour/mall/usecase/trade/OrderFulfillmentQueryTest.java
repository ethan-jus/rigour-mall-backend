package com.rigour.mall.usecase.trade;

import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.usecase.supply.StockPlanWorkflow;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class OrderFulfillmentQueryTest {
    @Test
    void missingWarehouseDoesNotClaimTheOrderHasNotStarted() {
        var beans = new DefaultListableBeanFactory();
        var query = new OrderFulfillmentQuery(beans.getBeanProvider(OrderFulfillment.class), mock(StockPlanWorkflow.class));
        assertThat(query.read("HISTORY", 1L, List.of())).isNull();
    }
}
