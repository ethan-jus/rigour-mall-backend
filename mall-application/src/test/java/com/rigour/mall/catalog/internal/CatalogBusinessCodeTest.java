package com.rigour.mall.catalog.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Locale;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

class CatalogBusinessCodeTest {

    @Test
    void listingNumberContainsOnlyThePrefixAndThirteenDigitMilliseconds() {
        assertThat(CatalogBusinessCode.listing(1_797_234_528_938L)).isEqualTo("SAL-1797234528938");
        assertThatThrownBy(() -> CatalogBusinessCode.listing(999_999_999_999L))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> CatalogBusinessCode.listing(10_000_000_000_000L))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @ResourceLock(Resources.LOCALE)
    void padsOrdinaryPromotionSequenceToAtLeastThreeAsciiDigits() {
        Locale previous = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"));
            assertThat(CatalogBusinessCode.promotion(1L)).isEqualTo("PR-001");
            assertThat(CatalogBusinessCode.promotion(999L)).isEqualTo("PR-999");
            assertThat(CatalogBusinessCode.promotion(1_000L)).isEqualTo("PR-1000");
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, previous);
        }
    }

    @Test
    void startsTheListingSequenceAtTheCurrentTimeWhenNoNumberIsReserved() {
        var mapper = mock(CatalogBusinessSequenceMapper.class);
        var sequences = new CatalogBusinessSequences(mapper);
        when(mapper.updateLastAllocated(eq("LISTING"), anyLong(), eq(5L))).thenReturn(1);
        long before = System.currentTimeMillis();

        long first = sequences.reserveListings(5L, 1);

        assertThat(first).isBetween(before, System.currentTimeMillis());
        verify(mapper).updateLastAllocated("LISTING", first, 5L);
    }

    @Test
    void reservesAContinuousRangeAfterTheHighWaterMarkWhenTheClockIsBehindIt() {
        var mapper = mock(CatalogBusinessSequenceMapper.class);
        var sequences = new CatalogBusinessSequences(mapper);
        long lastAllocated = System.currentTimeMillis() + 60_000L;
        when(mapper.lockLastAllocated("LISTING")).thenReturn(lastAllocated);
        when(mapper.updateLastAllocated("LISTING", lastAllocated + 500L, 5L)).thenReturn(1);

        long first = sequences.reserveListings(5L, 500);

        assertThat(first).isEqualTo(lastAllocated + 1L);
        verify(mapper).updateLastAllocated("LISTING", lastAllocated + 500L, 5L);
        assertThat(LongStream.range(first, first + 500L).mapToObj(CatalogBusinessCode::listing).toList())
                .hasSize(500).doesNotHaveDuplicates().allMatch(number -> number.matches("SAL-[0-9]{13}"));
    }
}
