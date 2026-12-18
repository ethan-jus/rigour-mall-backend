package com.rigour.mall.customer.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.customer.api.ClubDirectory.ClubLevelRuleItem;
import com.rigour.mall.customer.internal.ClubLevelProgress.Purchase;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClubLevelProgressTest {
    private static ClubLevelRuleItem rule(long id, String code, long threshold, String discount) {
        return new ClubLevelRuleItem(id, "v1", code, code, BigDecimal.valueOf(threshold), new BigDecimal(discount), "ACTIVE", 1);
    }

    private final List<ClubLevelRuleItem> rules = List.of(rule(1, "C", 1000, "0.95"),
            rule(2, "B", 5000, "0.8"), rule(3, "A", 10000, "0.7"), rule(4, "D", 20000, "0.65"));

    private static Purchase purchase(String tier, long previous, String total) {
        return new Purchase(1L, 3L, tier, BigDecimal.valueOf(previous), new BigDecimal(total));
    }

    @Test
    void paid4288PromotesToCWhileManualBWithZeroPaidKeepsItsLevel() {
        assertThat(ClubLevelProgress.promotion(purchase("NORMAL", 0, "4288.00"), rules).levelCode()).isEqualTo("C");
        assertThat(ClubLevelProgress.promotion(purchase("B", 0, "0.00"), rules)).isNull();
        assertThat(ClubLevelProgress.promotion(purchase("B", 0, "4288.00"), rules)).isNull();
    }

    @Test
    void inclusiveBoundariesAndCrossingMultipleTiers() {
        assertThat(ClubLevelProgress.promotion(purchase("NORMAL", 0, "999.99"), rules)).isNull();
        for (var rule : rules) {
            assertThat(ClubLevelProgress.promotion(purchase("NORMAL", 0, rule.minCompletedAmount().toPlainString()), rules))
                    .isEqualTo(rule);
        }
        assertThat(ClubLevelProgress.promotion(purchase("C", 1100, "11000"), rules).levelCode()).isEqualTo("A");
    }

    @Test
    void refundsReplaysHigherManualAndRetiredLevelsDoNotDowngradeOrReapply() {
        assertThat(ClubLevelProgress.promotion(purchase("A", 12000, "900"), rules)).isNull();
        assertThat(ClubLevelProgress.promotion(purchase("B", 5000, "5000"), rules)).isNull();
        assertThat(ClubLevelProgress.promotion(purchase("A", 0, "1600"), rules)).isNull();
        assertThat(ClubLevelProgress.promotion(purchase("F", 20000, "24000"), rules)).isNull();
    }

    @Test
    void writesOneSnapshotOnlyWhenTheVersionedUpdateSucceeds() {
        var mapper = mock(ClubMapper.class);
        var progress = new ClubLevelProgress(mapper, new IdGenerator(1));
        var purchase = purchase("C", 1100, "5200");
        when(mapper.changedPurchases()).thenReturn(List.of(purchase));
        when(mapper.lockEffectiveRules()).thenReturn(rules);
        when(mapper.updateProgress(purchase, "B")).thenReturn(1, 0);
        progress.reconcile();
        progress.reconcile();
        verify(mapper).recordPromotion(anyLong(), eq(purchase), eq(rules.get(1)));
    }
}
