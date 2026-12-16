package com.rigour.mall.usecase.trade;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.supply.api.OrderFulfillment.LineProgress;
import com.rigour.mall.supply.api.OrderFulfillment.Progress;
import com.rigour.mall.supply.api.OrderFulfillment.Stage;
import com.rigour.mall.trade.api.OrderReadLine;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OrderFulfillmentSnapshotTest {
    private static final String ORDER = "DD126160017817604097";
    private static final long ID = 9007199254740993L;
    private static final List<OrderReadLine> SALES = List.of(line("SALE", 0));
    private static final LineProgress READY = detail("SALE", 3, 0, 0);

    @Test
    void creationRequiresCompleteMatchedLinesAtTheirAssignedWarehouses() {
        var both = List.of(line("SALE", 0), line("GIFT", 0));
        var gift = detail("GIFT", 2, 1, 0);
        var waiting = new Progress(ORDER, Stage.WAITING_STOCK, List.of(gift, READY));
        assertThat(OrderFulfillmentSnapshot.created(ORDER, 5, both, waiting)).isTrue();
        assertThat(OrderFulfillmentSnapshot.created(ORDER, 5, SALES, progress(Stage.READY_TO_SHIP, READY))).isTrue();
        assertThat(OrderFulfillmentSnapshot.created(ORDER, 5, SALES, waiting)).isFalse();
        assertThat(OrderFulfillmentSnapshot.created(ORDER, 6, both, waiting)).isFalse();
        assertThat(OrderFulfillmentSnapshot.created("OTHER", 5, both, waiting)).isFalse();
        assertThat(OrderFulfillmentSnapshot.created(ORDER, 5, both, progress(Stage.READY_TO_SHIP, READY, READY))).isFalse();
        assertThat(OrderFulfillmentSnapshot.created(ORDER, 5, both, progress(Stage.NOT_STARTED))).isFalse();
        assertThat(OrderFulfillmentSnapshot.created(ORDER, 5, both, progress(Stage.CANCELLED))).isFalse();
        assertThat(OrderFulfillmentSnapshot.created(ORDER, 5, SALES, progress(Stage.READY_TO_SHIP,
                new LineProgress("SALE", ID, "TASK", "OTHER", 3, 3, 0, 0, null)))).isFalse();
        assertThat(OrderFulfillmentSnapshot.created(ORDER, 5, List.of(line("SALE", 3)),
                progress(Stage.SHIPPED, detail("SALE", 0, 0, 3)))).isFalse();
    }

    @Test
    void partialShipmentTakesPrecedenceOverRemainingShortageAndPreservesLongKeys() {
        var sources = List.of(line("SALE", 1), line("GIFT", 0));
        var sale = detail("SALE", 2, 0, 1);
        var gift = detail("GIFT", 0, 3, 0);
        var result = read(sources, progress(Stage.PARTIAL_SHIPPED, gift, sale));
        assertThat(result.warehouseCodes()).containsOnly("WH");
        var view = result.view(Map.of(), new OrderDetailLabels(Map.of()), false);
        assertThat(view.stage()).isEqualTo("PARTIAL_SHIPPED");
        assertThat(view.lines().getFirst().lineId()).isEqualTo("9007199254740993");
        assertThat(view.lines().getFirst().warehouseName()).isNull();
        assertThat(view.lines().getFirst().shippedQty()).isEqualTo(1);
        assertThat(view.lines().getLast().shortageQty()).isEqualTo(3);
        assertThat(view.lines().getLast().urgentPlanNo()).isNull();
        assertThat(read(sources, progress(Stage.WAITING_STOCK, sale, gift))).isNull();
        assertThat(read(sources, progress(Stage.SHIPPED, sale, gift))).isNull();
        assertThat(read(List.of(line("SALE", 3)), progress(Stage.SHIPPED, detail("SALE", 0, 0, 3)))).isNotNull();
        assertThat(read(SALES, progress(Stage.CANCELLED))).isNotNull();
    }

    @Test
    void corruptResponsesDoNotProducePlaceholderProgress() {
        assertThat(read(SALES, null)).isNull();
        assertThat(read(SALES, new Progress(ORDER, null, List.of()))).isNull();
        assertThat(read(SALES, new Progress(ORDER, Stage.NOT_STARTED, null))).isNull();
        assertThat(read(SALES, progress(Stage.NOT_STARTED, READY))).isNull();
        assertThat(read(SALES, progress(Stage.WAITING_STOCK, READY))).isNull();
        assertThat(read(SALES, progress(Stage.READY_TO_SHIP))).isNull();
        assertThat(read(SALES, progress(Stage.READY_TO_SHIP, detail("SALE", 4, -1, 0)))).isNull();
        assertThat(read(SALES, progress(Stage.READY_TO_SHIP, detail("SALE", 2, 0, 0)))).isNull();
        assertThat(read(SALES, progress(Stage.READY_TO_SHIP, detail("GIFT", 3, 0, 0)))).isNull();
        assertThat(read(SALES, progress(Stage.READY_TO_SHIP,
                new LineProgress("SALE", ID - 1, "TASK", "WH", 3, 3, 0, 0, null)))).isNull();
        assertThat(read(SALES, progress(Stage.READY_TO_SHIP,
                new LineProgress("SALE", ID, "TASK", "WH", 4, 4, 0, 0, null)))).isNull();
        assertThat(read(SALES, progress(Stage.PARTIAL_SHIPPED, detail("SALE", 2, 0, 1)))).isNull();
        // 三个整型相加若溢出恰好会变回 3。
        assertThat(read(List.of(line("SALE", 5)), progress(Stage.SHIPPED,
                detail("SALE", Integer.MAX_VALUE, Integer.MAX_VALUE, 5)))).isNull();
    }

    @Test
    void acceptsSixtyShippedWhileFortyStillMissingThenReservedAtTheLocalWarehouse() {
        var order = List.of(new OrderReadLine(5, ID, "商品", null, 100, 60, 0, null, null,
                "SALE", "SP", "SKU", null, null, "WH", null, null, null, null));
        var waiting = new LineProgress("SALE", ID, "TASK", "WH", 100, 0, 40, 60, "PLAN");
        var arrived = new LineProgress("SALE", ID, "TASK", "WH", 100, 40, 0, 60, "PLAN");
        assertThat(read(order, progress(Stage.PARTIAL_SHIPPED, waiting))).isNotNull();
        assertThat(read(order, progress(Stage.PARTIAL_SHIPPED, arrived))).isNotNull();
        assertThat(read(order, progress(Stage.SHIPPED, arrived))).isNull();
        assertThat(read(order, progress(Stage.SHIPPED, new LineProgress(
                "SALE", ID, "TASK", "WH", 100, 0, 0, 100, "PLAN")))).isNull();
    }

    private static OrderFulfillmentSnapshot read(List<OrderReadLine> lines, Progress response) {
        return OrderFulfillmentSnapshot.match(ORDER, 5, lines, response);
    }

    private static Progress progress(Stage stage, LineProgress... lines) {
        return new Progress(ORDER, stage, List.of(lines));
    }

    private static LineProgress detail(String kind, int reserved, int shortage, int shipped) {
        return new LineProgress(kind, ID, "TASK", "WH", 3, reserved, shortage, shipped, "PLAN");
    }

    private static OrderReadLine line(String kind, int shipped) {
        return new OrderReadLine(5, ID, "商品", null, 3, shipped, 0, null, null,
                kind, "SP", "SKU", null, null, "WH", null, null, null, null);
    }
}
