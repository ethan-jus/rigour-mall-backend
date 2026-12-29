package com.rigour.mall.usecase.trade.checkout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.catalog.api.CheckoutCatalog;
import com.rigour.mall.catalog.api.checkout.CheckoutGiftRule;
import com.rigour.mall.catalog.api.checkout.CheckoutOffer;
import com.rigour.mall.catalog.api.checkout.CheckoutPromotionItem;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import com.rigour.mall.contract.api.ContractTemplate;
import com.rigour.mall.credit.api.CreditConditions;
import com.rigour.mall.customer.api.CheckoutClub;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.DispatchWarehouse;
import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.usecase.dictionary.ProductUnitLabels;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

class QuoteTicketsTest {
    @Test
    void previewCannotCarryThePreviousDueDatePastBeijingMidnight() {
        var quote = Instant.parse("2026-12-31T15:59:30Z");
        var midnight = Instant.parse("2026-12-31T16:00:00Z");
        assertThat(QuoteTickets.expiresAt(quote, quote, true)).isEqualTo(midnight);
        assertThat(QuoteTickets.expiresAt(quote, quote, false)).isEqualTo(quote.plusSeconds(600));
        assertThat(QuoteTickets.expiresAt(midnight, midnight, true)).isEqualTo(midnight.plusSeconds(900));
        assertThatThrownBy(() -> QuoteTickets.expiresAt(midnight, quote, true)).isInstanceOf(BizException.class);
        var utc = LocalDateTime.parse("2026-12-17T15:59:59");
        assertThat(CreditContractPreview.dueDate(utc, 7)).isEqualTo(LocalDate.parse("2026-12-24"));
        assertThat(CreditContractPreview.dueDate(utc, 15)).isEqualTo(LocalDate.parse("2027-01-01"));
        assertThat(CreditContractPreview.dueDate(utc, 30)).isEqualTo(LocalDate.parse("2027-01-16"));
        assertThat(CreditContractPreview.dueDate(utc.plusSeconds(1), 30)).isEqualTo(LocalDate.parse("2027-01-17"));
    }

    @Test
    void cashQuoteRechecksClubRateAndChosenPromotionEvenWhenPayableIsUnchanged() {
        var flow = new PricingFlow(OrderSettlementMode.CASH);
        var gift = giftRule(1, "110.0000", 1);
        var quoted = flow.facts("0.91", "0.80", gift, null, null, false);
        // 2 箱 × 6 件 × 10 元，满 110 元即赠；等级 8 折优于基础 9.1 折。
        assertThat(quoted.pricing().payable()).isEqualByComparingTo("96.00");
        assertThat(quoted.pricing().gifts()).hasSize(1);
        var frozen = FrozenGiftRules.read(FrozenGiftRules.snapshot(gift));
        assertThat(frozen.minOrderAmount()).isEqualByComparingTo("110.0000");
        var ticket = flow.issue(quoted);
        assertThat(ticket.selectionId()).isEqualTo("MZ1");
        flow.tickets.verify(ticket, flow.facts("0.91", "0.80", gift, null, null, true));
        flow.reject(ticket, flow.facts("0.91", "0.85", gift, null, null, true));
        flow.reject(ticket, flow.facts("0.70", "0.80", gift, null, null, true));
        flow.reject(ticket, flow.facts("0.91", "0.80", giftRule(2, "110.0000", 1), null, null, true));
        flow.reject(ticket, flow.facts("0.91", "0.80", giftRule(1, "110.0001", 1), null, null, true));
        flow.reject(ticket, flow.facts("0.91", "0.80", giftRule(1, "110.0000", 2), null, null, true));
        assertThatThrownBy(() -> flow.facts("0.91", "0.80", null, null, null, true))
                .isInstanceOf(BizException.class).hasMessageContaining("赠品");
    }

    @Test
    void creditQuoteKeepsGiftsButUsesGrossAndRejectsAnyTermOrTemplateChange() {
        var flow = new PricingFlow(OrderSettlementMode.CREDIT);
        var gift = giftRule(1, "120.0000", 1);
        var original = new ContractTemplate(1L, "CT-15", 1, 1, "瑞盖体育商城");
        var quoted = flow.facts("0.91", "0.80", gift, term(15, 1), original, false);
        assertThat(quoted.pricing().payable()).isEqualByComparingTo("120.00");
        assertThat(quoted.pricing().gifts()).hasSize(1);
        var ticket = flow.issue(quoted);
        flow.tickets.verify(ticket, flow.facts("0.91", "0.80", gift, term(15, 1), original, true));
        flow.reject(ticket, flow.facts("0.91", "0.80", gift, term(15, 2), original, true));
        flow.reject(ticket, flow.facts("0.91", "0.80", gift, term(14, 1), original, true));
        flow.reject(ticket, flow.facts("0.91", "0.80", gift, term(15, 1), new ContractTemplate(2L, "CT-15", 2, 1, "新版供货方"), true));
        flow.reject(ticket, flow.facts("0.91", "0.80", giftRule(2, "120.0000", 1), term(15, 1), original, true));
    }

    private static CreditConditions term(int days, int version) {
        return new CreditConditions(1L, "C", "C15", "信用", days, version, "CT-15",
                new BigDecimal("120.00"), new BigDecimal("300.00"), new BigDecimal("160.00"), new BigDecimal("20.00"));
    }

    private static CheckoutGiftRule giftRule(long version, String minimum, int qty) {
        var gift = new CheckoutPromotionItem(7L, "G", 6L, "P2", "赠品", "规格", "件", qty,
                SaleUnitMode.SINGLE, 1, 1L, "CAT", null, null, "品类", null);
        return new CheckoutGiftRule(1, "MZ1", "满额赠", PromotionRuleType.DEFAULT_GIFT,
                new BigDecimal(minimum), version, null, gift);
    }

    /** 仅替代外部读接口和 Redis 存储，走实际计价、赠品冻结、报价签发和提交时的条件复核。 */
    private static class PricingFlow {
        private final QuoteTickets tickets;
        private final CheckoutCatalog catalog = mock(CheckoutCatalog.class);
        private final CheckoutCalculator calculator;
        private final OrderIntention intent;
        private final LocalDateTime now = LocalDateTime.of(2026, 12, 1, 0, 0);

        PricingFlow(OrderSettlementMode mode) {
            var redis = mock(StringRedisTemplate.class);
            when(redis.opsForValue()).thenReturn(mock());
            tickets = new QuoteTickets(redis, JsonMapper.shared());
            var supply = mock(OrderSupplyReads.class);
            when(supply.dispatchCandidates(eq("410100"), anyBoolean()))
                    .thenReturn(List.of(new DispatchWarehouse("HQ", "总部仓", true)));
            calculator = new CheckoutCalculator(catalog, supply, JsonMapper.shared());
            intent = new OrderIntention(1L, 2L, 3L, mode, mode == OrderSettlementMode.CREDIT ? "C15" : null,
                    CheckoutSource.CART, List.of(new PurchaseLine("ZS1", "A", 2)));
            var offer = new CheckoutOffer(1L, "ZS1", 2L, "P1", 3L, "A", "实购", "规格", "CAT", "品类",
                    "件", SaleUnitMode.CASE, 6, 6, "PIECE", 1, 1, BigDecimal.TEN, "v1", null, null, null, null);
            when(catalog.offers(eq(List.of("ZS1")), anyBoolean())).thenReturn(List.of(offer));
        }

        CheckoutFacts facts(String base, String level, CheckoutGiftRule gift, CreditConditions credit,
                            ContractTemplate template, boolean submit) {
            when(catalog.giftRules(List.of("A"), now, submit)).thenReturn(gift == null ? List.of() : List.of(gift));
            var club = new CheckoutClub(2L, "C", "俱乐部", "OWNER", null, new BigDecimal(level), true, true, null);
            var pricing = calculator.calculate(intent, "410100", club.levelDiscountRate(), new BigDecimal(base),
                    submit ? "MZ1" : null, now, submit, ProductUnitLabels.CODES);
            return new CheckoutFacts(null, club, null, pricing, credit, template, null, 3);
        }

        QuoteTicket issue(CheckoutFacts facts) {
            return facts.credit() == null ? tickets.issue(intent, facts, Instant.now(), null, null, "selected")
                    : tickets.issue(intent, facts, Instant.now(), 7L, "agreement", "selected");
        }

        void reject(QuoteTicket ticket, CheckoutFacts changed) {
            assertThatThrownBy(() -> tickets.verify(ticket, changed)).isInstanceOf(BizException.class)
                    .hasMessageContaining("重新预结算");
        }
    }
}
