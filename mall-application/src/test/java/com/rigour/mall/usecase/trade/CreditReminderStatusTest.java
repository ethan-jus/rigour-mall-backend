package com.rigour.mall.usecase.trade;

import static com.rigour.mall.usecase.trade.MiniOrderSummary.CreditReminderStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.credit.api.CreditInbox.Progress;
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
    void zeroDaysPreservesDueAndOverdueStatusWithoutSendingNotices() {
        var due = LocalDate.of(2027, 1, 1);
        assertThat(on(due.minusDays(1), due, due)).isNull();
        assertThat(on(due, due, due)).isEqualTo(DUE_TODAY);
        assertThat(on(due.plusDays(1), due, due)).isEqualTo(OVERDUE);
        assertThat(on(due.plusDays(1), null, due)).isNull();
        assertThat(on(due, due, null)).isNull();
    }

    @Test
    void policyChangesDoNotRepeatEarlyNoticeOrSuppressTodayAndOverdue() {
        var due = LocalDate.of(2027, 1, 1);
        var early = new Progress("order", true, false, null);
        assertThat(CreditReminderDelivery.node(due.minusDays(4), due, 3, null)).isNull();
        assertThat(CreditReminderDelivery.node(due.minusDays(3), due, 3, null)).isEqualTo("BEFORE_3D");
        assertThat(CreditReminderDelivery.node(due.minusDays(1), due, 0, null)).isNull();
        assertThat(CreditReminderDelivery.node(due.minusDays(1), due, 7, early)).isNull();
        assertThat(CreditReminderDelivery.node(due, due, 0, early)).isNull();
        assertThat(CreditReminderDelivery.node(due, due, 0, null)).isNull();
        assertThat(CreditReminderDelivery.node(due, due, 3, early)).isEqualTo("DUE_DAY");
        var atDue = new Progress("order", true, true, null);
        assertThat(CreditReminderDelivery.node(due, due, 3, atDue)).isNull();
        assertThat(CreditReminderDelivery.node(due.minusDays(2), due, 3, null)).isNull();
        assertThat(CreditReminderDelivery.node(due.minusDays(5), due, 5, early)).isNull();
        assertThat(CreditReminderDelivery.node(due.plusDays(1), due, 0, atDue)).isNull();
        assertThat(CreditReminderDelivery.node(due.plusDays(30), due, 0, atDue)).isNull();
    }

    @Test
    void currentPeriodIsAnchoredToTheDueDateEvenAfterAnOldNoticeOrAMissedScan() {
        var due = LocalDate.of(2028, 2, 27);
        var legacy = new Progress("order", true, true, due.plusDays(1));
        assertThat(CreditReminderDelivery.node(due.plusDays(1), due, 3, null)).isNull();
        assertThat(CreditReminderDelivery.node(due.plusDays(2), due, 3, legacy)).isNull();
        assertThat(CreditReminderDelivery.node(due.plusDays(3), due, 3, legacy)).isEqualTo("OVERDUE_3D");
        var sent = new Progress("order", true, true, due.plusDays(3));
        assertThat(CreditReminderDelivery.node(due.plusDays(3), due, 1, sent)).isNull();
        assertThat(CreditReminderDelivery.node(due.plusDays(5), due, 3, sent)).isNull();
        assertThat(CreditReminderDelivery.node(due.plusDays(5), due, 5, sent)).isEqualTo("OVERDUE_5D");
        assertThat(CreditReminderDelivery.node(due.plusDays(6), due, 3, sent)).isEqualTo("OVERDUE_6D");
        assertThat(CreditReminderDelivery.node(due.plusDays(7), due, 3, sent)).isNull();
        assertThat(CreditReminderDelivery.node(due.plusDays(10), due, 5, sent)).isEqualTo("OVERDUE_10D");
        assertThat(CreditReminderDelivery.node(due.plusDays(30), due, 30, null)).isEqualTo("OVERDUE_30D");
    }
}
