package com.rigour.mall.catalog.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
import com.rigour.mall.catalog.internal.model.SkuRow;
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
    private static final ListingImportSkuResolution MATCH = new ListingImportSkuResolution("SKU-A", false, null, null);

    @Test
    void acceptsBothBoundariesAndDoesNotDeriveTheNumberFromTheListingId() {
        for (long millis : new long[] {1_000_000_000_000L, 9_999_999_999_999L}) {
            var listing = draft(CatalogBusinessCode.listing(millis), "SPU-A", "SKU-A");
            assertThat(listing.saleProductNo()).isEqualTo("SAL-" + millis);
            assertThat(listing.id()).isEqualTo(17L);
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"SAL-999999999999", "SAL-10000000000000", "SAL-0000000000001",
            "SAL-1797234528938-1", "SAL-+1797234528938", "sal-1797234528938", "SAL-1797234528938 ",
            "SAL-１７９７２３４５２８９３８", "DD1797234528938"})
    void rejectsNonCanonicalOrHistoricalNumbersOnlyOnInsert(String number) {
        assertThatThrownBy(() -> draft(number, "SPU-A", "SKU-A"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("在售商品");
    }

    @Test
    void requiresBothReferencesEvenForAnImportedDraftWithoutImages() {
        assertThatThrownBy(() -> draft("SAL-1797234528938", null, "SKU-A"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> draft("SAL-1797234528938", "SPU-A", " "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesAnOverflowingBatchBeforeAdvancingTheSequence() {
        var mapper = mock(CatalogBusinessSequenceMapper.class);
        when(mapper.lockLastAllocated("LISTING")).thenReturn(9_999_999_999_998L);
        var sequences = new CatalogBusinessSequences(mapper);
        assertThatThrownBy(() -> sequences.reserveListings(1L, 2)).isInstanceOf(IllegalStateException.class);
        verify(mapper, never()).updateLastAllocated(anyString(), anyLong(), anyLong());
    }

    @Test
    void bothImportFormatsRejectAnInvalidAllocationBeforeWriting() {
        var mapper = mock(CatalogListingMapper.class);
        when(mapper.lockAvailableSku(null, "SKU-A", false)).thenReturn(new SkuRow(
                "SPU-A", "商品", "SKU-A", "单个", "CAT", "品类", "个", BigDecimal.ONE, 12, 1));
        var service = service(mapper);
        var row = new ListingImportDraft("SKU-A", SaleUnitMode.SINGLE, 1, "商品描述",
                List.of("catalog/a.jpg"), ListingStatus.PENDING, null);
        assertThatThrownBy(() -> service.importRow(1, row, ListingImportMode.CREATE_ONLY,
                ListingDuplicateStrategy.SKIP, false, 0)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.importPrototypeRow(1, MATCH, PATCH, ACTIONS, 0))
                .isInstanceOf(IllegalStateException.class);
        verify(mapper, never()).insert(any(ListingInsert.class));
        verify(mapper, never()).insertImages(anyList());
    }

    @Test
    void rejectsUnresolvedSpecificationsBeforeLookingUpOrSavingAListing() {
        var mapper = mock(CatalogListingMapper.class);
        var service = service(mapper);
        var ambiguous = new ListingImportSkuResolution(null, true, null, null);
        var row = new ListingImportDraft(" ", SaleUnitMode.SINGLE, 1, "商品描述",
                List.of("catalog/a.jpg"), ListingStatus.PENDING, null);
        assertThatThrownBy(() -> service.importPrototypeRow(1, ambiguous, PATCH, ACTIONS, 1_797_234_528_938L))
                .isInstanceOf(BizException.class).hasMessageContaining("SKU");
        assertThatThrownBy(() -> service.importRow(1, row, ListingImportMode.CREATE_ONLY,
                ListingDuplicateStrategy.SKIP, false, 1_797_234_528_938L))
                .isInstanceOf(BizException.class).hasMessageContaining("SKU");
        verifyNoInteractions(mapper);
    }

    @Test
    void acceptsOnlyTheNumberAllocatedToEachPromotionType() {
        for (long sequence : new long[] {1, 10, 999, 1000, Long.MAX_VALUE}) {
            String number = CatalogBusinessCode.promotion(sequence);
            assertThat(rule(PromotionRuleType.PRODUCT_GIFT, number).ruleNo()).isEqualTo(number);
            assertThatThrownBy(() -> rule(PromotionRuleType.DEFAULT_GIFT, number))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(rule(PromotionRuleType.DEFAULT_GIFT, "PR-DEFAULT-MINI_PROGRAM").ruleNo())
                .isEqualTo(CatalogBusinessCode.DEFAULT_PROMOTION);
        assertThatThrownBy(() -> rule(PromotionRuleType.DEFAULT_GIFT, "PR-DEFAULT-MINI_PROGRAM-17"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CatalogBusinessCode.promotion(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CatalogBusinessCode.promotion(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"PR-000", "PR-01", "PR-0001", "PR--01", "PR-+01", "pr-001", "PR-００１",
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
        return new CatalogListingService(mapper, new IdGenerator(1), mock(CatalogBusinessSequences.class),
                mock(PublicImageUrls.class));
    }
}
