package com.rigour.mall.catalog.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashSet;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

class CatalogBusinessCodeTest {

    @Test
    void preservesMillisecondsAndUnpaddedSequenceInListingNumber() {
        Instant createdAt = Instant.parse("2026-12-14T07:15:14.125Z");
        assertThat(CatalogBusinessCode.listing(1L, createdAt)).isEqualTo("SAL-1797232514125-1");
        assertThat(CatalogBusinessCode.listing(2L, createdAt.plusMillis(1))).isEqualTo("SAL-1797232514126-2");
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
    void keepsTheFullSequenceForAWholeImportInOneMillisecond() {
        var codes = new HashSet<String>();
        Instant createdAt = Instant.parse("2026-12-14T07:15:14.125Z");
        long firstId = Long.MAX_VALUE - 499L;
        for (int index = 0; index < 500; index++) {
            long id = firstId + index;
            String code = CatalogBusinessCode.listing(id, createdAt);
            assertThat(code).matches("SAL-1797232514125-[0-9]{1,19}").hasSizeLessThanOrEqualTo(40);
            assertThat(Long.parseLong(code.substring(code.lastIndexOf('-') + 1))).isEqualTo(id);
            codes.add(code);
        }

        assertThat(codes).hasSize(500);
    }
}
