package com.rigour.mall.credit.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.credit.api.AccountSettings.Mode;
import com.rigour.mall.credit.api.CreditConditions;
import com.rigour.mall.credit.api.CreditRepayments.Payment;
import com.rigour.mall.credit.internal.AccountRuleMapper.NewTerm;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class CreditNumberTest {
    @Test
    void aNewTermAndItsTemplateMustShareTheAssignedTermId() {
        var mode = new Mode("ZQ42", "七天账期", 7, true, "MB42");
        assertThat(new NewTerm(42, mode).value()).isEqualTo(mode);
        assertThatIllegalArgumentException().isThrownBy(() -> new NewTerm(43, mode));
        assertThatIllegalArgumentException().isThrownBy(() -> new NewTerm(42,
                new Mode("ZQ42", "七天账期", 7, true, "MB43")));
        assertThatIllegalArgumentException().isThrownBy(() -> new NewTerm(0,
                new Mode("ZQ0", "七天账期", 7, true, "MB0")));
    }

    @Test
    void onlyReadsActiveTermsAndRejectsLocksOutsideTransactions() {
        var mapper = mock(CheckoutCreditMapper.class);
        var credit = new DatabaseCheckoutCredit(mapper);
        assertThat(credit.options(" ")).isEmpty();
        assertThat(credit.conditions("CLUB", null, false)).isNull();
        assertThatThrownBy(() -> credit.conditions("CLUB", "NET15", true)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(mapper);
        var term = new CreditConditions("CLUB", "NET15", "15天账期", 15, 1, "CT-15");
        when(mapper.conditions("CLUB", "NET15", false)).thenReturn(term);
        assertThat(credit.conditions("CLUB", "NET15", false)).isEqualTo(term);
    }

    @Test
    void rejectsDuplicateOrMissingRepaymentKeysButKeepsOriginalHistoricalReferences() {
        var mapper = mock(CreditRepaymentMapper.class);
        var service = new DatabaseCreditRepayments(mapper, new IdGenerator(1));
        var first = payment("OLD-1", "AR-A");
        for (var invalid : List.of(payment("OLD-2", "AR-A"), payment("OLD-1", "AR-B"),
                payment(null, "AR-B"), payment("OLD-2", " "))) {
            assertThatThrownBy(() -> service.release(List.of(first, invalid), 1)).isInstanceOf(BizException.class);
        }
        verifyNoInteractions(mapper);
        assertThat(service.release(List.of(first), 1)).isZero();
        verify(mapper).reservations(List.of("OLD-1"));
    }

    @Test
    void rejectsSameAccountIdWithConflictingClubCodeBeforeReleasing() {
        var mapper = mock(CreditRepaymentMapper.class);
        when(mapper.reservations(List.of("DD1"))).thenReturn(List.of(
                new CreditRepaymentMapper.Reservation("DD1", 8, "OTHER", BigDecimal.ONE, BigDecimal.ZERO, "RESERVED")));
        when(mapper.accounts(List.of("CLUB"))).thenReturn(List.of(
                new CreditRepaymentMapper.Account(8, "CLUB", BigDecimal.ONE)));
        var service = new DatabaseCreditRepayments(mapper, new IdGenerator(1));
        assertThatThrownBy(() -> service.release(List.of(payment("DD1", "AR1")), 1)).isInstanceOf(BizException.class);
        verify(mapper, org.mockito.Mockito.never()).releaseAccounts(any(), anyLong());
    }

    private static Payment payment(String order, String receivable) {
        return new Payment(order, "CLUB", receivable, BigDecimal.ONE, BigDecimal.ONE);
    }
}
