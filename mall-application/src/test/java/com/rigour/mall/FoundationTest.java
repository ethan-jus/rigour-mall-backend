package com.rigour.mall.foundation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FoundationTest {
    @Test
    void snowflakeIdsArePositiveStrictlyIncreasingAndUnique() {
        IdGenerator generator = new IdGenerator(1L);
        Set<Long> seen = new HashSet<>();
        long previous = 0L;
        for (int i = 0; i < 5000; i++) {
            long id = generator.nextId();
            assertThat(id).isPositive().isGreaterThan(previous);
            assertThat(seen.add(id)).isTrue();
            previous = id;
        }
    }

    @Test
    void pageValidationRejectsOutOfRangeParameters() {
        assertThat(PageResponse.offset(2, 20)).isEqualTo(20);
        assertThatThrownBy(() -> PageResponse.validate(0, 20))
                .isInstanceOf(BizException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> PageResponse.validate(1, 101))
                .isInstanceOf(BizException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
