package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.supply.api.StockPlans.DeliveryItem;
import com.rigour.mall.supply.api.StockPlans.DispatchLine;
import com.rigour.mall.supply.api.StockPlans.Inspection;
import com.rigour.mall.supply.api.StockPlans.InspectionLine;
import com.rigour.mall.supply.api.StockPlans.Item;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockPlanRulesTest {
    @Test
    void piecesAreNotScaledAndBoxMultiplicationCannotWrap() {
        assertThat(StockPlanRules.pieces("BOX", 2, 12)).isEqualTo(24);
        assertThat(StockPlanRules.pieces("PIECE", Integer.MAX_VALUE, 12)).isEqualTo(Integer.MAX_VALUE);
        fails(ErrorCode.INVALID_PARAMETER, () -> StockPlanRules.pieces("BOX", Integer.MAX_VALUE, 12));
        fails(ErrorCode.INVALID_PARAMETER, () -> StockPlanRules.pieces("PIECE", 0, 12));
        fails(ErrorCode.INVALID_PARAMETER, () -> StockPlanRules.pieces("BOX", 1, -1));
        fails(ErrorCode.INVALID_PARAMETER, () -> StockPlanRules.pieces("PACK", 1, 12));
    }

    @Test
    void batchesCannotMixDestinationsOrCategoriesOrReuseOneLineTwice() {
        var items = Map.of(1L, item("1", "A", "甲"), 2L, item("2", "B", "甲"), 3L, item("3", "A", "乙"));
        var first = new DispatchLine(1, 2);
        for (long secondId : List.of(1L, 2L, 3L)) {
            fails(ErrorCode.INVALID_PARAMETER,
                    () -> StockPlanRules.shipment(items, List.of(first, new DispatchLine(secondId, 3))));
        }
        assertThat(StockPlanRules.shipment(items, List.of(new DispatchLine(1, 5)))).hasSize(1);
        fails(ErrorCode.STATE_CONFLICT, () -> StockPlanRules.shipment(items, List.of(new DispatchLine(1, 6))));
        fails(ErrorCode.NOT_FOUND, () -> StockPlanRules.shipment(items, List.of(new DispatchLine(9, 1))));
    }

    @Test
    void missingHistoricalCategoryCannotEstablishThatTwoLinesBelongTogether() {
        var items = Map.of(1L, item("1", "A", null), 2L, item("2", "A", null));
        var first = new DispatchLine(1, 1);
        assertThat(StockPlanRules.shipment(items, List.of(first))).hasSize(1);
        fails(ErrorCode.STATE_CONFLICT,
                () -> StockPlanRules.shipment(items, List.of(first, new DispatchLine(2, 1))));
    }

    @Test
    void inspectionsCannotOverflowOrAllocateTheSamePendingQuantityTwice() {
        var items = Map.of(1L, item("1", "A", "甲"));
        var batch = Map.of(2L, new DeliveryItem("2", "9", "1", 10, 3, 2, 5));
        var partial = new InspectionLine(2, 1, 2);
        var accepted = StockPlanRules.inspection(items, batch, inspection("破损", partial));
        assertThat(accepted.getFirst().line().qualifiedQty()).isOne();
        fails(ErrorCode.INVALID_PARAMETER, () -> StockPlanRules.inspection(items, batch, inspection(" ", partial)));
        fails(ErrorCode.INVALID_PARAMETER,
                () -> StockPlanRules.inspection(items, batch, inspection("破损", partial, partial)));
        fails(ErrorCode.STATE_CONFLICT,
                () -> StockPlanRules.inspection(items, batch, inspection("破损", new InspectionLine(2, Integer.MAX_VALUE, 1))));
        fails(ErrorCode.INVALID_PARAMETER,
                () -> StockPlanRules.inspection(items, batch, inspection("", new InspectionLine(2, -1, 2))));
        fails(ErrorCode.INVALID_PARAMETER,
                () -> StockPlanRules.inspection(items, batch, inspection("", new InspectionLine(2, 0, 0))));
    }

    private static Item item(String sku, String warehouse, String category) {
        return new Item(sku, sku, sku, "", "", "测试", category, "PIECE", 100, 12,
                100, 100, 100, 55, 5, 40, 5, LocalDate.of(2026, 12, 24), warehouse, warehouse,
                "地址", null, true, true, true, false, true, true);
    }

    private static Inspection inspection(String remark, InspectionLine... lines) {
        return new Inspection("test", remark, List.of(lines));
    }

    private static void fails(ErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                error -> assertThat(error.errorCode()).isEqualTo(code));
    }
}
