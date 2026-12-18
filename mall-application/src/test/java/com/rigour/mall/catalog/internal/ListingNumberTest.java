package com.rigour.mall.catalog.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.rigour.mall.catalog.api.CatalogOrderReferences;
import com.rigour.mall.catalog.api.dto.Actions;
import com.rigour.mall.catalog.api.dto.ListingImportDraft;
import com.rigour.mall.catalog.api.dto.ListingImportPatch;
import com.rigour.mall.catalog.api.dto.ListingImportSkuResolution;
import com.rigour.mall.catalog.api.enums.ListingDuplicateStrategy;
import com.rigour.mall.catalog.api.enums.ListingImportMode;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import com.rigour.mall.catalog.internal.model.ListingInsert;
import com.rigour.mall.catalog.internal.model.PromotionRuleInsert;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PublicImageUrls;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ListingNumberTest {
    private static final Actions ACTIONS = new Actions(true, true, false);
    private static final ListingImportPatch PATCH = new ListingImportPatch("SKU-A", null, null, null);

    @Test
    void requiresTheAssignedListingId() {
        var listing = draft(CatalogBusinessCode.LISTING.format(17), "SPU-A", "SKU-A");
        assertThat(listing.saleProductNo()).isEqualTo("ZS17");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"ZS18", "ZS017", "zs17", "SAL-1797234528938", "SAL-999999999999", "SAL-10000000000000", "SAL-0000000000001",
            "SAL-1797234528938-1", "SAL-+1797234528938", "sal-1797234528938", "SAL-1797234528938 ",
            "SAL-１７９７２３４５２８９３８", "DD1797234528938"})
    void rejectsNonCanonicalOrHistoricalNumbersOnlyOnInsert(String number) {
        assertThatThrownBy(() -> draft(number, "SPU-A", "SKU-A"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("在售商品");
    }

    @Test
    void requiresBothReferencesEvenForAnImportedDraftWithoutImages() {
        assertThatThrownBy(() -> draft("ZS17", null, "SKU-A"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> draft("ZS17", "SPU-A", " "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsUnresolvedSpecificationsBeforeLookingUpOrSavingAListing() {
        var mapper = mock(CatalogListingMapper.class);
        var service = service(mapper);
        var ambiguous = new ListingImportSkuResolution(null, true, null, null);
        var row = new ListingImportDraft(" ", SaleUnitMode.SINGLE, 1, "商品描述",
                List.of("catalog/a.jpg"), ListingStatus.PENDING, null);
        assertThatThrownBy(() -> service.importPrototypeRow(1, ambiguous, PATCH, ACTIONS))
                .isInstanceOf(BizException.class).hasMessageContaining("SKU");
        assertThatThrownBy(() -> service.importRow(1, row, ListingImportMode.CREATE_ONLY,
                ListingDuplicateStrategy.SKIP, false))
                .isInstanceOf(BizException.class).hasMessageContaining("SKU");
        verifyNoInteractions(mapper);
    }

    @Test
    void acceptsOnlyTheNumberAllocatedToEachPromotionType() {
        String number = CatalogBusinessCode.PROMOTION.format(17);
        assertThat(rule(PromotionRuleType.PRODUCT_GIFT, number).ruleNo()).isEqualTo(number);
        assertThatThrownBy(() -> rule(PromotionRuleType.DEFAULT_GIFT, number))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(rule(PromotionRuleType.DEFAULT_GIFT, "PR-DEFAULT-MINI_PROGRAM").ruleNo())
                .isEqualTo(CatalogBusinessCode.DEFAULT_PROMOTION);
        assertThatThrownBy(() -> rule(PromotionRuleType.DEFAULT_GIFT, "PR-DEFAULT-MINI_PROGRAM-17"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CatalogBusinessCode.PROMOTION.format(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CatalogBusinessCode.PROMOTION.format(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"MZ18", "MZ017", "mz17", "PR-001", "PR-000", "PR-01", "PR-0001", "PR--01", "PR-+01", "pr-001", "PR-００１",
            "PR-001 ", "PR-9223372036854775808", "PR-DEFAULT-MINI_PROGRAM"})
    void rejectsNonCanonicalProductGiftNumbers(String number) {
        assertThatThrownBy(() -> rule(PromotionRuleType.PRODUCT_GIFT, number))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("买赠");
    }

    private static ListingInsert draft(String number, String product, String sku) {
        return new ListingInsert(17L, number, "MINI_PROGRAM", product, sku, "商品", BigDecimal.ONE,
                ListingStatus.PENDING, SaleUnitMode.SINGLE, 1, 12, "", null, null, 1, 1);
    }

    private static PromotionRuleInsert rule(PromotionRuleType type, String number) {
        return new PromotionRuleInsert(17L, number, type, "赠品", BigDecimal.ONE, 1);
    }

    private static CatalogListingService service(CatalogListingMapper mapper) {
        return new CatalogListingService(mapper, new IdGenerator(1), mock(PublicImageUrls.class), mock(CatalogOrderReferences.class));
    }
}
