package com.rigour.mall.trade.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.trade.api.TradeOrderShipments.Shipment;
import com.rigour.mall.trade.api.TradeOrderShipments.ShippedLine;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShipmentValidationTest {
    private static final Instant TIME = Instant.parse("2026-12-16T03:00:00.654321987Z");
    private static final ShippedLine LINE = new ShippedLine("SALE", 1, 1);

    @Test
    void normalizesUtcToMicrosAndSortsDistinctSourcesWithoutModifyingCallerList() {
        var gift = new ShippedLine("GIFT", 1, 1);
        var last = new ShippedLine("SALE", Long.MAX_VALUE, Integer.MAX_VALUE);
        var lines = new ArrayList<>(List.of(last, LINE, gift));
        var result = DatabaseTradeOrderShipments.normalize(new Shipment("D".repeat(32), "S".repeat(32), TIME, 1, lines));
        assertThat(lines).containsExactly(last, LINE, gift);
        lines.clear();
        assertThat(result.lines()).containsExactly(gift, LINE, last);
        assertThat(result.shippedAt()).isEqualTo(Instant.parse("2026-12-16T03:00:00.654321Z"));
    }

    @Test
    void rejectsMalformedOrderBatchActorOrTimestamp() {
        var lines = List.of(LINE);
        invalid(null);
        invalid(new Shipment(null, "S", TIME, 1, lines));
        invalid(new Shipment("", "S", TIME, 1, lines));
        invalid(new Shipment("D", "S".repeat(33), TIME, 1, lines));
        invalid(new Shipment("D", "S\n", TIME, 1, lines));
        invalid(new Shipment("D", null, TIME, 1, lines));
        invalid(new Shipment("D", "S", TIME, 0, lines));
        invalid(new Shipment("D", "S", null, 1, lines));
        invalid(new Shipment("D", "S", Instant.MIN, 1, lines));
        invalid(new Shipment("D", "S", Instant.MAX, 1, lines));
    }

    @Test
    void rejectsMissingOrDuplicateSourcesAndNonPositiveQuantities() {
        invalid(new Shipment("D", "S", TIME, 1, null));
        invalid(new Shipment("D", "S", TIME, 1, List.of()));
        invalid(new Shipment("D", "S", TIME, 1, Collections.singletonList(null)));
        for (var bad : List.of(new ShippedLine("OTHER", 2, 1), new ShippedLine(null, 2, 1),
                new ShippedLine("SALE", 0, 1), new ShippedLine("GIFT", 2, 0),
                new ShippedLine("SALE", 2, -1), new ShippedLine("SALE", 1, 3))) {
            invalid(new Shipment("D", "S", TIME, 1, List.of(LINE, new ShippedLine("GIFT", 1, 1), bad)));
        }
    }

    private static void invalid(Shipment shipment) {
        assertThatThrownBy(() -> DatabaseTradeOrderShipments.normalize(shipment))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_PARAMETER));
    }
}
