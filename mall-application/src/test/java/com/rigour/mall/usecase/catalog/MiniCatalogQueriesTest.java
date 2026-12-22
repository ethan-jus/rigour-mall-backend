package com.rigour.mall.usecase.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.catalog.api.CheckoutCatalog;
import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.checkout.CheckoutGiftRule;
import com.rigour.mall.catalog.api.checkout.CheckoutPromotionItem;
import com.rigour.mall.catalog.api.dto.MiniProductDetail;
import com.rigour.mall.catalog.api.dto.Offer;
import com.rigour.mall.catalog.api.dto.Product;
import com.rigour.mall.catalog.api.dto.ProductSearch;
import com.rigour.mall.catalog.api.enums.CatalogSort;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.usecase.dictionary.ProductUnitLabels;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import tools.jackson.databind.ObjectMapper;

class MiniCatalogQueriesTest {
    private static final ProductUnitLabels UNITS = new ProductUnitLabels(Map.of("ROLL", "卷"), Map.of("箱", "整箱"));
    private static final Offer OFFER = new Offer("SAL03001", "CLOTH", "赛事绿", "ROLL", SaleUnitMode.CASE, 6,
            2, new BigDecimal("12.57"), "1.3.1.1", true);
    private static final MiniListingStock STOCK = new MiniListingStock("SAL03001", 4L, true, 16, 6,
            "GREEN", "CLOTH", "TABLE");
    private final ListingCatalog listings = mock(ListingCatalog.class);
    private final CheckoutCatalog rules = mock(CheckoutCatalog.class);
    private final MiniListingMapper mapper = mock(MiniListingMapper.class);
    private final OrderSupplyReads supply = mock(OrderSupplyReads.class);
    private final SystemDictionaries dictionaries = mock(SystemDictionaries.class);
    private final PaymentTerms payment = mock(PaymentTerms.class);
    private final MiniCatalogQueries queries = new MiniCatalogQueries(listings,
            new ListingImageLinks(mock(CosObjectStorage.class)), rules, mapper, supply, dictionaries, payment, new ObjectMapper());

    @BeforeEach
    void defaultCheckoutPolicy() {
        when(payment.checkoutPolicy(false)).thenReturn(new PaymentTerms.CheckoutPolicy(BigDecimal.ONE, BigDecimal.ZERO, 3));
    }

    @Test
    void belowCentWarningUsesRoundedTotalInsteadOfRoundedUnitPrice() {
        var offer = new Offer("ZS1001", "CLOTH", "按卷", "ROLL", SaleUnitMode.SINGLE, 1,
                1, new BigDecimal("0.01"), "1.1.1.1", true);
        var stock = new MiniListingStock("ZS1001", null, false, 1, 1, "GREEN", "CLOTH", null);
        var rate = new BigDecimal("0.4");
        var one = MiniCatalogQueries.estimate(offer, stock, null, UNITS, rate, null, List.of());
        assertThat(one.cashAmount()).isZero();
        assertThat(one.cashEstimateWarning()).contains("不足一分");
        var two = MiniCatalogQueries.estimate(offer, stock, 2, UNITS, rate, null, List.of());
        assertThat(two.cashPrice()).isZero();
        assertThat(two.cashAmount()).isEqualByComparingTo("0.01");
        assertThat(two.cashEstimateWarning()).isNull();
        var halfCent = MiniCatalogQueries.estimate(offer, stock, 1, UNITS, new BigDecimal("0.5"), null, List.of());
        assertThat(halfCent.cashAmount()).isEqualByComparingTo("0.01");
        assertThat(halfCent.cashEstimateWarning()).isNull();
    }

    @Test
    void boxMinimumIsRoundedUpAndEligiblePromotionsUseOriginalTotal() {
        var baseRate = new BigDecimal("0.8");
        var trigger = item("CLOTH", 4, SaleUnitMode.CASE, 6);
        var gift = item("BONUS", 1, SaleUnitMode.SINGLE, 1);
        var gifts = List.of(new CheckoutGiftRule(1, "GIFT1", "四箱买赠", PromotionRuleType.PRODUCT_GIFT,
                new BigDecimal("37"), 1, trigger, gift));
        var estimate = MiniCatalogQueries.estimate(OFFER, STOCK, null, UNITS, baseRate, Set.of("TABLE"), gifts);
        assertThat(estimate.quantity()).isEqualTo(3);
        assertThat(estimate.minOrderQuantity()).isEqualTo(3);
        assertThat(estimate.headquartersOnly()).isTrue();
        assertThat(estimate.unitName()).isEqualTo("整箱");
        assertThat(estimate.stockWarning()).isTrue();
        assertThat(estimate.stockQuantity()).isEqualTo(4L);
        assertThat(estimate.originalAmount()).isEqualByComparingTo("37.71");
        assertThat(estimate.cashPrice()).isEqualByComparingTo("10.06");
        assertThat(estimate.cashAmount()).isEqualByComparingTo("30.17");
        assertThat(estimate.savedAmount()).isEqualByComparingTo("7.54");
        var progress = estimate.promotions().getFirst();
        assertThat(progress.eligible()).isFalse();
        assertThat(progress.remainingQty()).isEqualTo(1);
        assertThat(progress.remainingAmount()).isZero();
        assertThat(progress.unitName()).isEqualTo("整箱");
        assertThat(progress.giftUnit()).isEqualTo("卷");
        var reached = MiniCatalogQueries.estimate(OFFER, STOCK, 4, UNITS, baseRate, Set.of("CLOTH"), gifts);
        assertThat(reached.promotions().getFirst().eligible()).isTrue();
        assertThat(reached.headquartersOnly()).isTrue();
        assertThat(reached.cashRate()).isEqualByComparingTo(baseRate);
        assertThat(reached.cashAmount()).isEqualByComparingTo("40.22");
    }

    @Test
    void listAndDetailUseOnlyCurrentBaseRateRegardlessOfRegionOrQuantity() {
        var request = new ProductSearch(null, null, CatalogSort.DEFAULT, 1, 10);
        var number = OFFER.offerId();
        when(listings.publishedProducts(request, List.of()))
                .thenReturn(PageResponse.of(List.of(card(number)), 1, 1, 10));
        when(listings.publishedProduct(number)).thenReturn(new MiniProductDetail(number, "SP001", "赛事绿",
                "GREEN", "台呢", OFFER.listPrice(), "商品描述", List.of(), List.of(OFFER), true, null));
        when(mapper.stock(null, 0, List.of(number))).thenReturn(List.of(STOCK));
        when(mapper.validRegion("410000", "410300")).thenReturn(true);
        when(dictionaries.productUnits()).thenReturn(UNITS);
        when(payment.checkoutPolicy(false)).thenReturn(
                new PaymentTerms.CheckoutPolicy(new BigDecimal("0.8"), BigDecimal.ZERO, 3),
                new PaymentTerms.CheckoutPolicy(new BigDecimal("0.8"), BigDecimal.ZERO, 3),
                new PaymentTerms.CheckoutPolicy(BigDecimal.ONE, BigDecimal.ZERO, 3));

        var card = queries.products(request, "410000", "410300").items().getFirst().purchase();
        assertThat(card.cashAmount()).isEqualByComparingTo("30.17");
        verifyNoInteractions(rules);
        var detail = queries.product(number, 4, null, null).purchase();
        assertThat(detail.cashRate()).isEqualByComparingTo(card.cashRate());
        assertThat(detail.cashAmount()).isEqualByComparingTo("40.22");
        var afterDisable = queries.product(number, 4, "410000", "410300").purchase();
        assertThat(afterDisable.cashAmount()).isEqualByComparingTo("50.28");
        assertThat(afterDisable.savedAmount()).isZero();
    }

    @Test
    void invalidBaseRateIsRejectedBeforeQuotation() {
        for (var rate : List.of(BigDecimal.ZERO, new BigDecimal("-0.1"), new BigDecimal("1.0001"))) {
            assertThatThrownBy(() -> MiniCatalogQueries.estimate(OFFER, STOCK, 3, UNITS, rate, null, List.of()))
                    .isInstanceOf(BizException.class).hasMessageContaining("现金折扣配置异常");
        }
    }

    @Test
    void missingFactsAreNotReportedAsZeroStockOrRegionalShipment() {
        var stock = new MiniListingStock("SAL03001", null, false, 1, 6, "GREEN", null, null);
        var estimate = MiniCatalogQueries.estimate(OFFER, stock, 1, UNITS, BigDecimal.ONE, null, List.of());
        assertThat(estimate.stockQuantity()).isNull();
        assertThat(estimate.headquartersOnly()).isNull();
        assertThat(estimate.cashRate()).isEqualByComparingTo("1");
        assertThat(estimate.cashAmount()).isEqualByComparingTo("12.57");
        assertThat(estimate.savedAmount()).isZero();
        assertThat(estimate.promotions()).isEmpty();
        assertThatThrownBy(() -> MiniCatalogQueries.estimate(OFFER, STOCK, 2, UNITS, BigDecimal.ONE, null, List.of()))
                .isInstanceOf(BizException.InvalidField.class).hasMessageContaining("起订量为 3整箱");
    }

    @Test
    void unavailableDispatchPolicyKeepsPricesAndDoesNotGuessShipment() {
        var request = new ProductSearch(null, null, CatalogSort.DEFAULT, 1, 10);
        var number = OFFER.offerId();
        when(listings.publishedProducts(request, List.of()))
                .thenReturn(PageResponse.of(List.of(card(number)), 1, 1, 10));
        when(listings.publishedProduct(number)).thenReturn(new MiniProductDetail(number, "SP001", "赛事绿",
                "GREEN", "台呢", OFFER.listPrice(), "商品描述", List.of(), List.of(OFFER), true, null));
        when(mapper.stock(null, 0, List.of(number))).thenReturn(List.of(STOCK));
        when(dictionaries.productUnits()).thenReturn(UNITS);
        when(supply.headquartersCategories(any(), eq(false)))
                .thenThrow(new QueryTimeoutException("策略读取超时"))
                .thenReturn("[", "[\"TABLE\"]");

        var preview = queries.products(request, null, null).items().getFirst().purchase();
        assertThat(preview.headquartersOnly()).isNull();
        assertThat(preview.stockQuantity()).isEqualTo(4L);
        assertThat(preview.originalAmount()).isEqualByComparingTo("37.71");
        var detail = queries.product(number, 4, null, null).purchase();
        assertThat(detail.headquartersOnly()).isNull();
        assertThat(detail.cashAmount()).isEqualByComparingTo("50.28");
        assertThat(queries.product(number, 4, null, null).purchase().headquartersOnly()).isTrue();
    }

    @Test
    void validatesRegionPairQuantityAndPageBeforeSearching() {
        var request = new ProductSearch(null, null, CatalogSort.DEFAULT, 1, 20);
        assertThatThrownBy(() -> queries.products(request, null, "410300")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> queries.products(request, "410000", "440100")).isInstanceOf(BizException.class);
        verify(mapper).validRegion("410000", "440100");
        assertThatThrownBy(() -> queries.product("SAL03001", 0, null, null)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> queries.product("SAL03001", 1_000_001, null, null)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> queries.products(new ProductSearch(null, null, CatalogSort.HOT, 1, 101), null, null))
                .isInstanceOf(BizException.class);
        verifyNoInteractions(listings, rules, supply, dictionaries);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void emptyPageNeverReadsRulesOrWarehouses() {
        var request = new ProductSearch(null, "样品", CatalogSort.PRICE_ASC, 3, 10);
        when(listings.publishedProducts(request, List.of())).thenReturn(PageResponse.of(List.of(), 12, 3, 10));
        var page = queries.products(request, null, null);
        assertThat(page.total()).isEqualTo(12);
        assertThat(page.items()).isEmpty();
        verifyNoInteractions(mapper, rules, supply, dictionaries);
    }

    @Test
    void hotPageUsesSingleBatchesAndDoesNotLoadGiftOrClientInformation() {
        var request = new ProductSearch("GREEN", null, CatalogSort.HOT, 2, 2);
        var other = new MiniListingStock("SAL03002", null, false, 1, 6, "GREEN", null, null);
        when(mapper.stock(request, 2, List.of())).thenReturn(List.of(STOCK, other));
        var items = List.of(card("SAL03001"), card("SAL03002"));
        when(listings.publishedProducts(request, List.of("SAL03001", "SAL03002")))
                .thenReturn(PageResponse.of(items, 4, 2, 2));
        when(dictionaries.productUnits()).thenReturn(UNITS);
        when(supply.headquartersCategories(any(), eq(false))).thenReturn("[\"TABLE\"]");
        var page = queries.products(request, null, null);
        assertThat(page.items()).hasSize(2);
        assertThat(page.items().getFirst().purchase().headquartersOnly()).isTrue();
        assertThat(page.items().getLast().purchase().headquartersOnly()).isFalse();
        assertThat(page.items().getLast().purchase().stockQuantity()).isNull();
        assertThat(page.items().getFirst().defaultOffer().baseUnit()).isEqualTo("卷");
        verify(mapper).stock(request, 2, List.of());
        verify(payment).checkoutPolicy(false);
        verify(dictionaries).productUnits();
        verify(supply).headquartersCategories(any(), eq(false));
        verifyNoMoreInteractions(mapper, rules, supply, dictionaries);
    }

    private static Product card(String number) {
        return new Product(number, "SP001", "赛事绿", "GREEN", "台呢", OFFER.listPrice(), null, true, OFFER, null);
    }

    private static CheckoutPromotionItem item(String sku, int quantity, SaleUnitMode mode, int pack) {
        return new CheckoutPromotionItem(1, sku, 2, "SP001", "竞技台呢", "标准", "ROLL",
                quantity, mode, pack, 1, "GREEN", null, null, "台呢", null);
    }
}
