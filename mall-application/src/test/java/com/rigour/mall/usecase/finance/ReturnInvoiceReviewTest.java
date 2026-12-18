package com.rigour.mall.usecase.finance;

import static com.rigour.mall.usecase.finance.ReturnInvoiceReview.estimate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.finance.ReturnInvoiceReview.Share;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReturnInvoiceReviewTest {
    private static final Share FIRST = share("A", "X", "80", "15");
    private static final Share OTHER = share("A", "Y", "20", "0");

    @Test
    void previousCreditAppliesOnlyToItsOwnOrderShare() {
        var shares = List.of(FIRST, OTHER);
        var x = estimate("X", new BigDecimal("50.50"), shares);
        assertThat(x.remainingIssued()).isEqualByComparingTo("65.00");
        assertThat(x.excess()).isEqualByComparingTo("14.50");
        assertThat(x.needsAllocationReview()).isFalse();
        assertThat(estimate("Y", new BigDecimal("20"), shares).excess()).isZero();
        assertThat(estimate("X", new BigDecimal("90"), shares).excess()).isZero();
    }

    @Test
    void multipleInvoicesRequireReviewWithoutSelectingAnInvoiceToCredit() {
        var result = estimate("X", BigDecimal.ZERO, List.of(FIRST, share("B", "X", "35", "0")));
        assertThat(result.excess()).isEqualByComparingTo("100.00");
        assertThat(result.needsAllocationReview()).isTrue();
        assertThat(estimate("X", BigDecimal.ZERO, List.of(share("A", "X", "80", "80"))).excess()).isZero();
    }

    @Test
    void neverInfersFromOtherOrdersOrIncompleteFacts() {
        for (var shares : List.of(List.of(OTHER), List.of(FIRST, FIRST), List.of(share("A", "X", "10", "11")),
                List.of(new Share(FIRST.original(), null)), List.of(share("A", "X", "10.001", "0")))) {
            assertThatThrownBy(() -> estimate("X", BigDecimal.ZERO, shares)).isInstanceOf(BizException.class);
        }
        assertThatThrownBy(() -> estimate("X", null, List.of(FIRST))).isInstanceOf(BizException.class);
    }

    private static Share share(String request, String order, String original, String credited) {
        return new Share(new InvoiceAllocation(request, order, new BigDecimal(original)), new BigDecimal(credited));
    }
}
