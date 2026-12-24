package com.rigour.mall.usecase.trade;

import static com.rigour.mall.usecase.trade.MiniOrderSummary.CreditReminderStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class CreditReminderStatusTest {
    @Test
    void threeDaysAreInclusiveAndTodayIsNotOverdue() {
        var due = LocalDate.of(2028, 3, 1);
        var start = due.minusDays(3);
        assertThat(on(due.minusDays(4), start, due)).isNull();
        assertThat(on(due.minusDays(3), start, due)).isEqualTo(DUE_SOON);
        assertThat(on(due.minusDays(1), start, due)).isEqualTo(DUE_SOON);
        assertThat(on(due, start, due)).isEqualTo(DUE_TODAY);
        assertThat(on(due.plusDays(1), start, due)).isEqualTo(OVERDUE);
    }

    @Test
    void zeroDaysDisablesAdvanceNoticeAndMissingEvidenceSuppressesAllReminders() {
        var due = LocalDate.of(2027, 1, 1);
        assertThat(on(due.minusDays(1), due, due)).isNull();
        assertThat(on(due, due, due)).isEqualTo(DUE_TODAY);
        assertThat(on(due.plusDays(1), due, due)).isEqualTo(OVERDUE);
        assertThat(on(due.plusDays(1), null, due)).isNull();
        assertThat(on(due, due, null)).isNull();
    }
}
