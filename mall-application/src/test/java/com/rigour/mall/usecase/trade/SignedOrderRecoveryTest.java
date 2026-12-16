package com.rigour.mall.usecase.trade;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.CheckoutContracts.SignedOrder;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class SignedOrderRecoveryTest {
    @SuppressWarnings("unchecked")
    private final ObjectProvider<OrderFulfillment> provider = mock(ObjectProvider.class);
    private final TradeOrderAdministration orders = mock(TradeOrderAdministration.class);
    private final CheckoutContracts contracts = mock(CheckoutContracts.class);
    private final OrderFulfillmentRelease release = mock(OrderFulfillmentRelease.class);
    private final SignedOrderRecovery job = new SignedOrderRecovery(provider, orders, contracts, release);

    @Test
    void missingWarehouseNeverReleasesAnOrder() {
        job.retry();
        verifyNoInteractions(orders, contracts, release);
    }

    @Test
    void scansBatchesWithoutLosingLaterOrdersOrBlockingOnAnInvalidContract() {
        var numbers = IntStream.rangeClosed(100, 149).mapToObj(i -> "DD" + i).toList();
        when(provider.getIfAvailable()).thenReturn(mock(OrderFulfillment.class));
        when(orders.awaitingSignature(null, 50)).thenReturn(numbers).thenReturn(List.of());
        when(orders.awaitingSignature("DD149", 50)).thenReturn(List.of("DD150"));
        when(contracts.signedOrders(numbers)).thenReturn(List.of(new SignedOrder("DD101", "CT1"), new SignedOrder("DD149", "CT2")));
        when(contracts.signedOrders(List.of("DD150"))).thenReturn(List.of(new SignedOrder("DD150", "CT3")));
        when(release.releaseCredit("DD101", "CT1")).thenThrow(BizException.stateConflict("签约依据不完整"));
        job.retry();
        job.retry();
        job.retry();
        verify(orders, times(2)).awaitingSignature(null, 50);
        verify(release).releaseCredit("DD101", "CT1");
        verify(release).releaseCredit("DD149", "CT2");
        verify(release).releaseCredit("DD150", "CT3");
    }
}
