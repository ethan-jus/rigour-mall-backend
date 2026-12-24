package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.VerifiedMandates.Evidence;
import com.rigour.mall.customer.api.CheckoutClub;
import com.rigour.mall.customer.api.CheckoutClubOption;
import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.finance.api.invoice.InvoiceReversals.Receipt;
import com.rigour.mall.finance.api.invoice.InvoiceSource;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.usecase.finance.InvoiceReversalReceipts;
import com.rigour.mall.usecase.trade.checkout.SigningAuthoritySync;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/** 已核验上游只在隔离环境替代。合同、财务、授权及回执落库使用真实服务。 */
class MallEvidenceWorkflowTest extends AdminHttpTestSupport {
    @MockitoBean CheckoutBuyerReads buyers;
    @MockitoBean CheckoutCustomerReads clubs;
    @Autowired CheckoutContracts contracts;
    @Autowired SigningAuthoritySync sync;
    @Autowired FinanceInvoices invoices;
    @Autowired InvoiceReversalReceipts reversals;
    @Autowired StaffPlatform staff;
    @Autowired TransactionTemplate tx;

    private StaffPlatform.Actor actor(String... excluded) {
        var s = staff.access("developer");
        var permissions = new java.util.HashMap<>(s.permissions());
        for (var code : excluded) permissions.remove(code);
        return new StaffPlatform.Actor(new StaffPlatform.Access(s.id(), s.username(), s.name(),
                s.epoch(), false, s.roles(), s.units(), s.enabledWarehouseUnits(), permissions), "127.0.0.1");
    }

    @Test
    void verifiedSourceBindsExactClubAndSignerAndCannotOverwriteEvidence() {
        var user = actor();
        var now = LocalDateTime.now(ZoneOffset.UTC).withNano(0);
        var parties = new CheckoutContracts.SigningAuthority("测试甲方", "AA", "测试乙方", "BB", "测试签署人", "AUTH-A");
        var evidence = new Evidence("CLUB-A", "USER-A", parties, now.minusMinutes(5), now.plusDays(1));
        when(buyers.lockActiveBuyer(1)).thenReturn(new CheckoutBuyer(1, "USER-A", "15500000000", now, 1));
        when(clubs.purchaseClubs(1, "15500000000")).thenReturn(List.of(new CheckoutClubOption(2, "CLUB-A", "甲", "OWNER")));
        var club = new CheckoutClub(2, "CLUB-A", "甲", "OWNER", null, null, true, true, "15500000000");
        when(clubs.club(1, "15500000000", 2, true)).thenReturn(club);
        assertThatThrownBy(() -> sync.accept(actor("orders.contractTemplates"), 1, evidence)).isInstanceOf(BizException.class);
        for (var invalid : List.of(new Evidence("CLUB-B", "USER-A", parties, now, null),
                new Evidence("CLUB-A", "USER-B", parties, now, null),
                new Evidence("CLUB-A", "USER-A", parties, now.plusDays(1), null),
                new Evidence("CLUB-A", "USER-A", parties, now.minusDays(1), now.minusHours(1)),
                new Evidence("CLUB-A", "USER-A", null, now, null))) {
            assertThatThrownBy(() -> sync.accept(user, 1, invalid)).isInstanceOf(BizException.class);
        }
        assertThat(contracts.authority("CLUB-A", "USER-A", false)).isNull();
        assertThat(sync.accept(user, 1, evidence)).isTrue();
        assertThat(sync.accept(user, 1, evidence)).isFalse();
        assertThatThrownBy(() -> sync.accept(user, 1, new Evidence("CLUB-A", "USER-A", parties, now, null)))
                .isInstanceOf(BizException.class);
        assertThat(contracts.authority("CLUB-A", "USER-A", false)).isEqualTo(parties);
        assertThat(contracts.authority("CLUB-B", "USER-A", false)).isNull();
    }

    @Test
    void twoVerifiedCreditsMustReachTheOriginalAmountBeforeReopening() {
        var user = actor();
        var r = blue("KP7813", "DD7813", "FP7813", "BLUE-C");
        var first = new Receipt("RED-C", r.requestNo(), r.orderNo(), r.blueNo(), r.printedNo(), r.version(),
                new BigDecimal("6.30"), r.issuedOn());
        assertThat(reversals.accept(user, first).created()).isTrue();
        assertThat(reversals.accept(user, first).created()).isFalse();
        assertThatThrownBy(() -> reversals.reopen(user, first)).isInstanceOf(BizException.class);
        assertThat(invoices.reserved(List.of(r.orderNo()), null)).hasSize(1);
        long version = invoices.find(r.requestNo()).version();
        var excess = new Receipt("RED-D", r.requestNo(), r.orderNo(), r.blueNo(), r.printedNo(), version,
                new BigDecimal("12.51"), r.issuedOn());
        assertThatThrownBy(() -> reversals.accept(user, excess)).isInstanceOf(BizException.class);
        var last = new Receipt("RED-D", r.requestNo(), r.orderNo(), r.blueNo(), r.printedNo(), version,
                new BigDecimal("12.50"), r.issuedOn());
        assertThat(reversals.accept(user, last).created()).isTrue();
        assertThat(invoices.reserved(List.of(r.orderNo()), null)).isEmpty();
        assertThat(invoices.find(r.requestNo())).isNull();
        assertThat(invoices.files(r.blueNo())).hasSize(1);
    }

    private Receipt blue(String request, String order, String blue, String printed) {
        var user = actor();
        var amount = new BigDecimal("18.80");
        var allocations = List.of(new InvoiceAllocation(request, order, amount));
        var day = LocalDate.now(ZoneOffset.ofHours(8));
        tx.executeWithoutResult(s -> {
            invoices.apply(request, "USER-A", null, new InvoiceProfile("测试", null, null, "VAT_NORMAL", null),
                    allocations, user.access().id());
            invoices.issue(invoices.find(request), allocations, new InvoiceSource(blue, printed,
                    day.minusDays(1).atStartOfDay().minusHours(8), "invoice.pdf", "{}", 100), user.access().id());
        });
        return new Receipt("RED-A", request, order, blue, printed, invoices.find(request).version(), amount, day);
    }

    @Test
    void onlyOneFullMatchingReceiptReleasesReservation() throws Exception {
        var user = actor();
        var r = blue("KP7811", "DD7811", "FP7811", "BLUE-A");
        var b = blue("KP7812", "DD7812", "FP7812", "BLUE-B");
        assertThatThrownBy(() -> reversals.accept(actor("invoiceDone.reverse"), r)).isInstanceOf(BizException.class);
        long v = r.version();
        for (var invalid : List.of(
                new Receipt("RED-A", b.requestNo(), r.orderNo(), r.blueNo(), r.printedNo(), v, r.amount(), r.issuedOn()),
                new Receipt("RED-A", r.requestNo(), b.orderNo(), r.blueNo(), r.printedNo(), v, r.amount(), r.issuedOn()),
                new Receipt("RED-A", r.requestNo(), r.orderNo(), b.blueNo(), r.printedNo(), v, r.amount(), r.issuedOn()),
                new Receipt("RED-A", r.requestNo(), r.orderNo(), r.blueNo(), b.printedNo(), v, r.amount(), r.issuedOn()),
                new Receipt("RED-A", r.requestNo(), r.orderNo(), r.blueNo(), r.printedNo(), v + 1, r.amount(), r.issuedOn()),
                new Receipt("RED-A", r.requestNo(), r.orderNo(), r.blueNo(), r.printedNo(), v, r.amount(), r.issuedOn().minusDays(2)),
                new Receipt("RED-A", r.requestNo(), r.orderNo(), r.blueNo(), r.printedNo(), v, new BigDecimal("18.81"), r.issuedOn()))) {
            assertThatThrownBy(() -> reversals.accept(user, invalid)).isInstanceOf(BizException.class);
        }
        tx.executeWithoutResult(s -> {
            assertThat(reversals.accept(user, r).created()).isTrue();
            s.setRollbackOnly();
        });
        assertThat(invoices.reserved(List.of(r.orderNo()), null)).hasSize(1);
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> perform = () -> {
                gate.await(10, TimeUnit.SECONDS);
                return reversals.accept(user, r).created();
            };
            var first = pool.submit(perform);
            var second = pool.submit(perform);
            assertThat(first.get(15, TimeUnit.SECONDS)).isNotEqualTo(second.get(15, TimeUnit.SECONDS));
        }
        assertThat(reversals.accept(user, r).created()).isFalse();
        assertThatThrownBy(() -> reversals.accept(user, b)).isInstanceOf(BizException.class);
        assertThat(invoices.find(r.requestNo())).isNull();
        assertThat(invoices.files(r.blueNo())).hasSize(1);
        assertThat(invoices.reserved(List.of(r.orderNo()), null)).isEmpty();
        assertThat(invoices.reserved(List.of(b.orderNo()), null)).hasSize(1);
    }
}
