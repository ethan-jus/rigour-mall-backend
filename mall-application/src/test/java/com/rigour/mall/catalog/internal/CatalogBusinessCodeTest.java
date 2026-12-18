package com.rigour.mall.catalog.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PrefixedId;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class CatalogBusinessCodeTest {
    @Test
    void validatesPrefixesAndRequiresCanonicalPositiveLongs() {
        for (String prefix : new String[] {null, "", "Z", "zs", "A1", "XS ", "ZZZ"}) {
            assertThatThrownBy(() -> new PrefixedId(prefix)).isInstanceOf(IllegalArgumentException.class);
        }
        var listing = CatalogBusinessCode.LISTING;
        for (long id : new long[] {1, 17, Long.MAX_VALUE}) {
            String number = listing.format(id);
            assertThat(number).isEqualTo("ZS" + id);
            assertThat(listing.matches(number, id)).isTrue();
            assertThat(listing.parse(number)).hasValue(id);
            assertThat(CatalogBusinessCode.PROMOTION.parse(number)).isEmpty();
        }
        for (String bad : new String[] {null, "", "ZS", "ZS0", "ZS01", "ZS-1", "ZS+1", "zs1", "ZS１",
                "ZS1 ", "ZS1\n", "ZS9223372036854775808", "ZS92233720368547758070", "SAL-1780000000201"}) {
            assertThat(listing.parse(bad)).isEmpty();
        }
        assertThatThrownBy(() -> listing.format(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> listing.format(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void concurrentImportsUseTheAllocatedIdsWithoutDuplicateNumbers() {
        var ids = new IdGenerator(1);
        var numbers = IntStream.range(0, 4096).parallel()
                .mapToObj(i -> CatalogBusinessCode.LISTING.format(ids.nextId())).toList();
        assertThat(numbers).hasSize(4096).doesNotHaveDuplicates();
    }
}
