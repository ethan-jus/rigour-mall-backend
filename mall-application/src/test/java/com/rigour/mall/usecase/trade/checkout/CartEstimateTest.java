package com.rigour.mall.usecase.trade.checkout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.catalog.api.CheckoutCatalog;
import com.rigour.mall.catalog.api.checkout.CheckoutOffer;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.trade.api.CartLine;
import com.rigour.mall.trade.api.TradeCart;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.dictionary.ProductUnitLabels;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CartEstimateTest {
    @Test
    void unavailableSkuGivesJustOneActionAtEachStage() {
        var line = new PurchaseLine("ZS1", "A", 1);
        assertThatThrownBy(() -> CheckoutCalculator.price(line, null, false))
                .isInstanceOf(BizException.class).hasMessage("商品已停售或暂不可售，请重新选择商品");
        assertThatThrownBy(() -> CheckoutCalculator.price(line, null, true))
                .isInstanceOfSatisfying(BizException.class, error -> {
                    assertThat(error.reason()).isEqualTo(TradeError.QUOTED_OFFER_CHANGED);
                    assertThat(error).hasMessage("商品已停售或暂不可售，请重新预结算");
                });
    }

    @Test
    void currentPriceExceedsLineStoragePrecisionOnlyForTheAffectedQuantity() {
        var view = estimate("6000000000000000.00", 2, "1.00", false);
        var item = view.items().getFirst();
        assertThat(item.available()).isFalse();
        assertThat(item.unavailableReason()).isEqualTo(TradeError.GOODS_AMOUNT_INVALID.detail());
        assertThat(view.goodsAmount()).isZero();
        assertThat(view.selectedQuantity()).isZero();
        assertThat(estimate("9999999999999999.99", 1, "1.00", false).goodsAmount())
                .isEqualByComparingTo("9999999999999999.99");
    }

    @Test
    void cashBelowOneCentWarnsWithoutRejectingTheSkuOrOtherSettlementModes() {
        var one = estimate("0.01", 1, "0.40", false);
        assertThat(one.items().getFirst().available()).isTrue();
        assertThat(one.payableAmount()).isZero();
        assertThat(warning(one)).isEqualTo(TradeError.PAYABLE_BELOW_CENT.detail());
        var two = estimate("0.01", 1, "0.40", true);
        assertThat(two.payableAmount()).isEqualByComparingTo("0.01");
        assertThat(warning(two)).isEmpty();
        assertThat(warning(estimate("0.01", 1, "0.50", false))).isEmpty();
    }

    @Test
    void combinedOverflowWarningStillAllowsSettlingOneLine() {
        var both = estimate("5000000000000000.00", 1, "0.90", true);
        assertThat(both.selectedQuantity()).isEqualTo(2);
        assertThat(warning(both)).isEqualTo(TradeError.GOODS_AMOUNT_INVALID.detail());
        assertThat(warning(estimate("5000000000000000.00", 1, "0.90", false))).isEmpty();
    }

    @Test
    void cashDisplayUsesOriginalPriceAndCumulativeRounding() {
        var two = estimate("10.01", 1, "0.5", true);
        assertThat(two.items()).extracting(CartView.CartItem::cashUnitPrice)
                .containsExactly(new BigDecimal("5.01"), new BigDecimal("5.01"));
        assertThat(two.items().getFirst().cashLineAmount()).isEqualByComparingTo("5.01");
        assertThat(two.items().getLast().cashLineAmount()).isEqualByComparingTo("5.00");
        assertThat(two.payableAmount()).isEqualByComparingTo("10.01");
        var line = estimate("10.01", 2, "0.50", false).items().getFirst();
        assertThat(line.unitPrice()).isEqualByComparingTo("10.01");
        assertThat(line.lineAmount()).isEqualByComparingTo("20.02");
        assertThat(line.cashLineAmount()).isEqualByComparingTo("10.01");
        var unselected = estimate("1280", 2, "0.80", false, false);
        assertThat(unselected.items().getFirst().cashUnitPrice()).isEqualByComparingTo("1024.00");
        assertThat(unselected.items().getFirst().cashLineAmount()).isNull();
        assertThat(unselected.payableAmount()).isZero();
        var invalid = estimate("6000000000000000.00", 2, "1.00", false).items().getFirst();
        assertThat(invalid.cashUnitPrice()).isNull();
        assertThat(invalid.cashLineAmount()).isNull();
    }

    private String warning(CartView view) {
        var value = JsonMapper.builder().build().valueToTree(view).path("cashEstimateWarning");
        return value.isString() ? value.asString() : "";
    }

    private CartView estimate(String price, int quantity, String rate, boolean another) {
        return estimate(price, quantity, rate, another, true);
    }

    private CartView estimate(String price, int quantity, String rate, boolean another, boolean selected) {
        var buyers = mock(CheckoutBuyerReads.class);
        var catalog = mock(CheckoutCatalog.class);
        var cart = mock(TradeCart.class);
        var subjects = mock(MiniCheckoutSubjects.class);
        var units = mock(SystemDictionaries.class);
        when(buyers.findActiveBuyer(1L)).thenReturn(new CheckoutBuyer(1L, "U1", null, null, 1));
        when(units.productUnits()).thenReturn(ProductUnitLabels.CODES);
        when(subjects.policy(false)).thenReturn(new PaymentTerms.CheckoutPolicy(new BigDecimal(rate), null, 0));
        List<CartLine> lines = (another ? List.of("A", "B") : List.of("A")).stream()
                .map(s -> new CartLine(s.equals("A") ? 2L : 1L, "ZS" + s, s, quantity, selected, 1)).toList();
        when(cart.items("U1", "", false)).thenReturn(lines);
        when(catalog.offers(lines.stream().map(CartLine::offerId).toList(), false)).thenReturn(lines.stream()
                .map(row -> new CheckoutOffer(row.id(), row.offerId(), 1, "P1", row.id(), row.skuCode(),
                        "商品", "规格", "CAT", "品类", "PCS", SaleUnitMode.SINGLE, 1, 1, "PIECE", 1, 1,
                        new BigDecimal(price), "v1", null, null, null, null)).toList());
        return new MiniCart(buyers, subjects, cart, catalog, units, null, null, null).get(1, null);
    }
}
