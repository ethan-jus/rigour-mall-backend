package com.rigour.mall.usecase.finance.returns;

import static com.rigour.mall.usecase.finance.returns.ReturnSettlement.estimate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.catalog.api.checkout.CheckoutGiftRule;
import com.rigour.mall.catalog.api.checkout.CheckoutPromotionItem;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.usecase.finance.returns.ReturnSettlement.Credit;
import com.rigour.mall.usecase.finance.returns.ReturnSettlement.Freight;
import com.rigour.mall.usecase.finance.returns.ReturnSettlement.Line;
import com.rigour.mall.usecase.finance.returns.ReturnSettlement.Order;
import com.rigour.mall.usecase.finance.returns.ReturnSettlement.Processed;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ReturnSettlementTest {
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final Freight FREE = new Freight(ZERO, ZERO, Processed.NONE);
    private static final Processed NONE = Processed.NONE;

    /** 一箱三件折后 100 元，另一个规格折后 80 元。以手算金额核对实退、冲减与尾差。 */
    @ParameterizedTest(name = "已退{0}件，再退至{1}件，第二款退{2}件，已办或在途{3}，应处理{4}")
    @CsvSource({
            "0,1,0,0,33.33", "0,2,0,0,66.66", "0,3,0,0,100",
            "0,0,1,0,80", "0,1,1,0,113.33", "0,3,1,0,180",
            "1,2,0,33.33,33.33", "1,3,0,33.33,66.67", "1,3,1,33.33,146.67",
            "2,3,0,66.66,33.34", "2,3,1,66.66,113.34", "3,3,1,100,80"
    })
    void returnLinesSettleOnceAcrossPaymentAndPostingStates(int prior, int quantity, int other,
                                                             BigDecimal previous, BigDecimal expected) {
        // 现金已付、账期已付及账期未付。每一档再区分上次已办和上次在途。
        for (var mode : List.of(OrderSettlementMode.CASH, OrderSettlementMode.CREDIT)) {
            for (boolean paid : List.of(true, false)) {
                if (!paid && mode == OrderSettlementMode.CASH) continue;
                for (boolean pending : List.of(false, true)) {
                    var history = new Processed(!paid && !pending ? previous : ZERO, paid && !pending ? previous : ZERO,
                            !paid && pending ? previous : ZERO, paid && pending ? previous : ZERO);
                    var released = paid ? n(180) : pending ? ZERO : previous;
                    var credit = mode == OrderSettlementMode.CASH ? Credit.NONE : new Credit(true, n(180), released);
                    var order = new Order("DD123", 2, mode, n(180), paid ? n(180) : ZERO, history, credit);
                    var lines = List.of(
                            new Line("DD123", 1, 2, "A", 1, 3, 3, n(125), n(100), quantity, history),
                            new Line("DD123", 2, 2, "B", 1, 1, 1, n(100), n(80), other, NONE));
                    var result = estimate(order, lines, FREE);
                    assertThat(result.available()).as("%s 已付=%s 在途=%s 上次件数=%s", mode, paid, pending, prior)
                            .isEqualByComparingTo(expected);
                    assertThat(result.refund()).isEqualByComparingTo(paid ? expected : ZERO);
                    assertThat(result.adjustment()).isEqualByComparingTo(paid ? ZERO : expected);
                    assertThat(result.release()).isEqualByComparingTo(result.adjustment());
                    assertThat(result.netReceivedAfter().add(result.unpaidAfter()).add(expected).add(previous))
                            .isEqualByComparingTo("180");
                    assertThat(result.remaining().quantities().get("A")).isEqualTo(3 - quantity);
                }
            }
        }
    }

    @Test
    void splitCasesLeaveTheLastCentOnTheFinalUnitAndTreatFreightSeparately() {
        // 一箱三件，折前 12 元、折后 10 元。前两件已退 6.66 元，最后一件应退 3.34 元。
        var paid = new Processed(ZERO, new BigDecimal("6.66"), ZERO, ZERO);
        var order = new Order("DD", 2, OrderSettlementMode.CASH, n(15), n(15), paid, Credit.NONE);
        var line = new Line("DD", 1, 2, "A", 1, 3, 3, n(12), n(10), 3, paid);
        var result = estimate(order, List.of(line), new Freight(n(5), n(2), NONE));
        assertThat(result.lines().getFirst().available()).isEqualByComparingTo("3.34");
        assertThat(result.freight()).isEqualByComparingTo("2");
        assertThat(result.refund()).isEqualByComparingTo("5.34");
        assertThat(result.netReceivedAfter()).isEqualByComparingTo("3");
        assertThat(result.release()).isZero();
    }

    @Test
    void onlyTheUnpaidPartReducesCreditAndNoReservationMeansNoRelease() {
        var unpaid = credit(2, 0, NONE, reserved(0));
        assertThat(unpaid.adjustment()).isEqualByComparingTo("200");
        assertThat(unpaid.release()).isEqualByComparingTo("200");
        assertThat(unpaid.refund()).isZero();
        assertThat(unpaid.unpaidAfter()).isEqualByComparingTo("800");
        assertThat(unpaid.closeUnpaid()).isFalse();
        assertThat(credit(2, 0, NONE, Credit.NONE).release()).isZero();
        var historic = credit(2, 900, NONE, reserved(900));
        assertThat(historic.partialReceipt()).isTrue();
        assertThat(historic.adjustment()).isEqualByComparingTo("100");
        assertThat(historic.release()).isEqualByComparingTo("100");
        assertThat(historic.refund()).isEqualByComparingTo("100");
        assertThat(historic.unpaidAfter()).isZero();
        assertThat(historic.netReceivedAfter()).isEqualByComparingTo("800");
    }

    @Test
    void onlyAnUnpaidFullReturnClosesAnOutstandingReceivable() {
        var unpaid = credit(10, 0, NONE, reserved(0));
        assertThat(unpaid.closeUnpaid()).isTrue();
        assertThat(unpaid.unpaidAfter()).isZero();
        assertThat(unpaid.release()).isEqualByComparingTo("1000");
        var paid = credit(10, 1000, NONE, reserved(1000));
        assertThat(paid.closeUnpaid()).isFalse();
        assertThat(paid.refund()).isEqualByComparingTo("1000");
        assertThat(paid.release()).isZero();
        assertThat(paid.netReceivedAfter()).isZero();
    }

    @Test
    void subtractsCompletedAndPendingExactlyOnceAcrossRepeatedReturns() {
        var reduced = new Processed(n(200), ZERO, ZERO, ZERO);
        assertThat(credit(3, 0, reduced, reserved(200)).available()).isEqualByComparingTo("100");
        var pending = new Processed(n(200), ZERO, n(100), ZERO);
        assertThat(credit(3, 0, pending, reserved(200)).available()).isZero();
        var refunded = new Processed(ZERO, n(100), ZERO, n(100));
        assertThat(credit(3, 1000, refunded, reserved(1000)).refund()).isEqualByComparingTo("100");
        var mixed = new Processed(n(100), n(50), ZERO, n(50));
        var result = credit(3, 900, mixed, reserved(1000));
        assertThat(result.refund()).isEqualByComparingTo("100");
        assertThat(result.release()).isZero();
        assertThat(result.netReceivedAfter()).isEqualByComparingTo("700");
    }

    @Test
    void rejectsOverReturnMissingOrMismatchedVersionsAndFreight() {
        assertThatThrownBy(() -> credit(11, 0, NONE, reserved(0))).isInstanceOf(BizException.class);
        var order = new Order("DD", 2, OrderSettlementMode.CREDIT, n(1000), ZERO, NONE, Credit.NONE);
        var other = new Line("DD", 1, 1, "A", 1, 10, 10, n(1000), n(1000), 1, NONE);
        assertThatThrownBy(() -> estimate(order, List.of(other), FREE)).hasMessageContaining("版本");
        var foreign = new Line("OTHER", 1, 2, "A", 1, 10, 10, n(1000), n(1000), 1, NONE);
        assertThatThrownBy(() -> estimate(order, List.of(foreign), FREE)).hasMessageContaining("所属订单");
        var invalid = new Line("DD", 1, 2, "A", 1, 10, 9, n(1000), n(1000), 1, NONE);
        assertThatThrownBy(() -> estimate(order, List.of(invalid), FREE)).hasMessageContaining("箱规");
        var line = new Line("DD", 1, 2, "A", 1, 10, 10, n(1000), n(1000), 1, NONE);
        assertThatThrownBy(() -> estimate(order, List.of(line, line), FREE)).hasMessageContaining("重复");
        assertThatThrownBy(() -> estimate(order, List.of(line), null)).hasMessageContaining("快照");
        assertThatThrownBy(() -> estimate(order, List.of(line), new Freight(n(1), n(2), NONE)))
                .hasMessageContaining("运费");
        assertThatThrownBy(() -> estimate(order, List.of(line), new Freight(n(1), ZERO, NONE)))
                .hasMessageContaining("原订单金额");
    }

    @Test
    void cannotOffsetAnOverpaidLineWithAnotherOrAssumeMissingCreditIsZero() {
        var prior = new Processed(n(200), ZERO, ZERO, ZERO);
        var order = new Order("DD", 2, OrderSettlementMode.CREDIT, n(1000), ZERO, prior, Credit.NONE);
        var first = new Line("DD", 1, 2, "A", 5, 1, 5, n(500), n(500), 1, prior);
        var second = new Line("DD", 2, 2, "B", 5, 1, 5, n(500), n(500), 2, NONE);
        assertThatThrownBy(() -> estimate(order, List.of(first, second), FREE)).hasMessageContaining("累计核准额");
        assertThatThrownBy(() -> credit(2, 0, NONE, null)).hasMessageContaining("占额历史");
        assertThatThrownBy(() -> credit(2, 0, NONE, new Credit(false, n(10), ZERO))).hasMessageContaining("无占额");
        assertThatThrownBy(() -> credit(2, 0, NONE, reserved(1001))).hasMessageContaining("释放记录");
        assertThatThrownBy(() -> credit(2, 0, new Processed(ZERO, ZERO, ZERO, n(1)), reserved(0)))
                .hasMessageContaining("在途金额");
    }

    @Test
    void originalPromotionUsesPreDiscountAmountsAndOnlyMatchingBoxes() {
        var rule = rule(300);
        var gift = new ReturnGifts.Gift("DD", "RULE", 7, "GIFT", 6, 5, 1, 2);
        // A 实购两箱每箱三件，折前 300 元，另购 B 一件折前 150 元。
        var threshold = basket(3);
        assertThat(threshold.remaining().gross()).isEqualByComparingTo("300");
        assertThat(ReturnGifts.estimate(threshold, gift, rule).toRecover()).isZero();
        assertThat(ReturnGifts.estimate(threshold, gift, rule(301)).toRecover()).isEqualTo(2);
        // 金额满足，A 只剩两件，按原活动不足一箱。不追未实签、已追回或豁免的数量。
        var lost = ReturnGifts.estimate(basket(4), gift, rule(1));
        assertThat(lost.stillDue()).isZero();
        assertThat(lost.toRecover()).isEqualTo(2);
    }

    @Test
    void defaultGiftUsesOnlyTheOriginalThresholdAndDoesNotChargeTheCustomer() {
        var rule = new CheckoutGiftRule(1, "RULE", "满额赠", PromotionRuleType.DEFAULT_GIFT,
                n(300), 7, null, sku("GIFT", 2));
        var gift = new ReturnGifts.Gift("DD", "RULE", 7, "GIFT", 6, 6, 0, 0);
        assertThat(ReturnGifts.estimate(basket(3), gift, rule).stillDue()).isEqualTo(6);
        var result = basket(4);
        assertThat(ReturnGifts.estimate(result, gift, rule).toRecover()).isEqualTo(6);
        assertThat(result.refund()).isEqualByComparingTo("160");
    }

    @ParameterizedTest(name = "退货后折前剩 300.00 元，活动门槛 {0} 元，应追回 {1} 件")
    @CsvSource({"299.9999,0", "300.0000,0", "300.0001,6"})
    void frozenGiftThresholdKeepsFourDecimalPlaces(BigDecimal threshold, int recover) {
        var settlement = basket(3);
        var gift = new ReturnGifts.Gift("DD", "RULE", 7, "GIFT", 6, 6, 0, 0);
        for (var type : List.of(PromotionRuleType.PRODUCT_GIFT, PromotionRuleType.DEFAULT_GIFT)) {
            var condition = type == PromotionRuleType.PRODUCT_GIFT ? sku("A", 1) : null;
            var rule = new CheckoutGiftRule(1, "RULE", "活动", type, threshold, 7, condition, sku("GIFT", 2));
            var estimate = ReturnGifts.estimate(settlement, gift, rule);
            assertThat(estimate.toRecover()).isEqualTo(recover);
            assertThat(estimate.stillDue()).isEqualTo(6 - recover);
        }
        assertThat(settlement.refund()).isEqualByComparingTo("120.00");
        assertThatThrownBy(() -> ReturnSettlement.money(threshold)).hasMessageContaining("精度");
    }

    @Test
    void giftThresholdMustMatchTheOriginalPromotionDomain() {
        var gift = new ReturnGifts.Gift("DD", "RULE", 7, "GIFT", 6, 6, 0, 0);
        var settlement = basket(3);
        for (String invalid : new String[] {null, "-0.0001", "0", "1.23456", "100000000000000000"}) {
            var rule = new CheckoutGiftRule(1, "RULE", "满额赠", PromotionRuleType.DEFAULT_GIFT,
                    invalid == null ? null : new BigDecimal(invalid), 7, null, sku("GIFT", 2));
            assertThatThrownBy(() -> ReturnGifts.estimate(settlement, gift, rule)).hasMessageContaining("门槛");
        }
        assertThat(ReturnGifts.estimate(settlement, gift, rule(0)).stillDue()).isEqualTo(6);
    }

    @Test
    void refusesUnknownOriginalPromotionsAndContradictoryGiftCounts() {
        var basket = basket(3);
        var wrongVersion = new ReturnGifts.Gift("DD", "RULE", 9, "GIFT", 6, 5, 1, 2);
        assertThatThrownBy(() -> ReturnGifts.estimate(basket, wrongVersion, rule(300))).hasMessageContaining("版本");
        var excess = new ReturnGifts.Gift("DD", "RULE", 7, "GIFT", 6, 1, 1, 2);
        assertThatThrownBy(() -> ReturnGifts.estimate(basket, excess, rule(300))).hasMessageContaining("签收");
        var gift = new ReturnGifts.Gift("DD", "RULE", 7, "GIFT", 6, 0, 0, 0);
        assertThatThrownBy(() -> ReturnGifts.estimate(basket, gift, rule(451))).hasMessageContaining("未满足");
    }

    private static ReturnSettlement.Estimate credit(int approved, int received, Processed history, Credit credit) {
        var order = new Order("DD", 2, OrderSettlementMode.CREDIT, n(1000), n(received), history, credit);
        var line = new Line("DD", 1, 2, "A", 2, 5, 10, n(1000), n(1000), approved, history);
        return estimate(order, List.of(line), FREE);
    }

    private static ReturnSettlement.Estimate basket(int returned) {
        var order = new Order("DD", 2, OrderSettlementMode.CASH, n(360), n(360), NONE, Credit.NONE);
        return estimate(order, List.of(
                new Line("DD", 1, 2, "A", 2, 3, 6, n(300), n(240), returned, NONE),
                new Line("DD", 2, 2, "B", 1, 1, 1, n(150), n(120), 0, NONE)), FREE);
    }

    private static CheckoutGiftRule rule(int minimum) {
        return new CheckoutGiftRule(1, "RULE", "买赠", PromotionRuleType.PRODUCT_GIFT,
                n(minimum), 7, sku("A", 1), sku("GIFT", 2));
    }

    private static CheckoutPromotionItem sku(String code, int boxes) {
        return new CheckoutPromotionItem(1, code, 2, "PRODUCT", "商品", "规格", "件",
                boxes, SaleUnitMode.CASE, 3, 1, null, null, null, "耗材", null);
    }

    private static Credit reserved(int released) {
        return new Credit(true, n(1000), n(released));
    }

    private static BigDecimal n(int yuan) {
        return BigDecimal.valueOf(yuan);
    }
}
