package com.rigour.mall.usecase.trade.checkout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class QuoteTicketsTest {
    @Test
    void previewCannotCarryThePreviousDueDatePastBeijingMidnight() {
        var quote = Instant.parse("2026-12-31T15:59:30Z");
        var midnight = Instant.parse("2026-12-31T16:00:00Z");
        assertThat(QuoteTickets.expiresAt(quote, quote, true)).isEqualTo(midnight);
        assertThat(QuoteTickets.expiresAt(quote, quote, false)).isEqualTo(quote.plusSeconds(600));
        assertThat(QuoteTickets.expiresAt(midnight, midnight, true)).isEqualTo(midnight.plusSeconds(600));
        assertThatThrownBy(() -> QuoteTickets.expiresAt(midnight, quote, true)).isInstanceOf(BizException.class);
        var utc = LocalDateTime.parse("2026-12-17T15:59:59");
        assertThat(CreditContractPreview.dueDate(utc, 7)).isEqualTo(LocalDate.parse("2026-12-24"));
        assertThat(CreditContractPreview.dueDate(utc, 15)).isEqualTo(LocalDate.parse("2027-01-01"));
        assertThat(CreditContractPreview.dueDate(utc, 30)).isEqualTo(LocalDate.parse("2027-01-16"));
        assertThat(CreditContractPreview.dueDate(utc.plusSeconds(1), 30)).isEqualTo(LocalDate.parse("2027-01-17"));
    }
}
