package com.rigour.mall.trade.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.SalesOrderNumber;
import com.rigour.mall.trade.internal.model.CheckoutOrderInsert;
import org.junit.jupiter.api.Test;

class SalesOrderNumberTest {
    @Test
    void derivesNumberOnlyFromPositiveOrderId() {
        assertThat(SalesOrderNumber.fromId(1)).isEqualTo("DD1");
        assertThat(SalesOrderNumber.fromId(Long.MAX_VALUE)).isEqualTo("DD9223372036854775807");
        assertThatIllegalArgumentException().isThrownBy(() -> SalesOrderNumber.fromId(0));
        assertThatIllegalArgumentException().isThrownBy(() -> SalesOrderNumber.fromId(-1));
    }

    @Test
    void rejectsNonCanonicalOrMismatchedNumberBeforeMapperCall() {
        for (var mode : OrderSettlementMode.values()) {
            assertThat(row(11L, "DD11", mode).orderNo()).isEqualTo("DD11");
            for (String number : new String[] {null, "", "QA-11", "DD-11", "DD12", "DD011", "dd11", "DD11 ", "ＤＤ11"}) {
                assertThatIllegalArgumentException().isThrownBy(() -> row(11L, number, mode));
            }
            assertThatIllegalArgumentException().isThrownBy(() -> row(null, "DD11", mode));
            assertThatIllegalArgumentException().isThrownBy(() -> row(0L, "DD0", mode));
            assertThatIllegalArgumentException().isThrownBy(() -> row(-1L, "DD-1", mode));
        }
    }

    private static CheckoutOrderInsert row(Long id, String orderNo, OrderSettlementMode mode) {
        return new CheckoutOrderInsert(id, orderNo, "CLUB", mode, "BUYER", "CLUB", null, null,
                1, null, null, null, null, null, null, null, null, null, null, null);
    }
}
