package com.rigour.mall.finance.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.foundation.BizException;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class FinanceNumberTest {
    @Test
    void createsOnlyCanonicalNumbersFromPositiveIds() {
        assertThat(FinanceNumber.RECEIVABLE.generate(11)).isEqualTo("AR11");
        assertThat(FinanceNumber.RECEIPT.generate(12)).isEqualTo("SK12");
        assertThat(FinanceNumber.SUPPLIER_PAYMENT.generate(13)).isEqualTo("FK13");
        assertThat(FinanceNumber.INVOICE_REQUEST.generate(14)).isEqualTo("KP14");
        assertThat(FinanceNumber.INVOICE.generate(15)).isEqualTo("FP15");
        for (var kind : FinanceNumber.values()) {
            kind.requireGenerated(kind.generate(Long.MAX_VALUE));
            assertThatThrownBy(() -> kind.generate(0)).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> kind.generate(-1)).isInstanceOf(BizException.class);
        }
    }

    @Test
    void requiresAssignedIdsAndKeepsExternalSerialsIndependent() {
        FinanceNumber.RECEIPT.requireBound(12L, "SK12");
        assertThatThrownBy(() -> FinanceNumber.RECEIPT.requireBound(13L, "SK12")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> FinanceNumber.SUPPLIER_PAYMENT.requireBound(null, "FK1")).isInstanceOf(BizException.class);
        assertThat(FinanceNumber.validExternalSerial("00001019")).isTrue();
        assertThat(FinanceNumber.validExternalSerial("W".repeat(128))).isTrue();
        for (String bad : new String[] {null, "", " ", "\u00A0", "WX 101", "WX\n101", "A\0B", "W".repeat(129)}) {
            assertThat(FinanceNumber.validExternalSerial(bad)).isFalse();
        }
    }

    @Test
    void rejectsMalformedNewInvoiceNumbersWithoutChangingExistingReferences() {
        for (var no : new String[] {null, "", "KP", "KP0", "KP01", "KP-1", "KP+1", "kp1", "KP１", "KP1 ",
                "KP9223372036854775808", "FP1", "QA-1"}) {
            assertThatThrownBy(() -> FinanceNumber.INVOICE_REQUEST.requireGenerated(no)).isInstanceOf(BizException.class);
        }
        assertThatThrownBy(() -> FinanceNumber.INVOICE.requireGenerated("KP1")).isInstanceOf(BizException.class);
        var historical = new InvoiceAllocation("KP-OLD", "DD1", new BigDecimal("1.20"));
        assertThat(FinanceAmounts.invoiceTotal("KP-OLD", List.of(historical))).isEqualByComparingTo("1.20");
        var second = new InvoiceAllocation("KP-OLD", "DD2", new BigDecimal("2.05"));
        assertThatThrownBy(() -> FinanceAmounts.invoiceTotal("KP-OLD", List.of(historical, second)))
                .isInstanceOfSatisfying(BizException.class,
                        failure -> assertThat(failure.reason()).isEqualTo(FinanceError.INVOICE_ORDER_LINK_INVALID));
    }

    @Test
    void rejectsDuplicateOrdersAndCrossRequestAllocations() {
        var line = new InvoiceAllocation("KP1", "DD1", BigDecimal.ONE);
        assertThatThrownBy(() -> FinanceAmounts.invoiceTotal("KP1", List.of())).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> FinanceAmounts.invoiceTotal("KP1", List.of(line, line))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> FinanceAmounts.invoiceTotal("KP2", List.of(line)))
                .isInstanceOfSatisfying(BizException.class, failure -> {
                    assertThat(failure.reason()).isEqualTo(FinanceError.ALLOCATION_ORDER_INVALID);
                    assertThat(failure.reason().number()).isEqualTo("72000029");
                    assertThat(failure.reason().detail()).isEqualTo("发票须关联本次申请及一个有效销售订单号");
                });
        assertThat(FinanceError.INVOICE_MIXED_OWNERS.number()).isEqualTo("72000051");
        assertThat(FinanceError.INVOICE_MIXED_OWNERS.detail()).isEqualTo("开票订单与申请人或采购主体不一致");
    }

    @Test
    void rejectsFractionalCentsAndOverflowOnSingleOrder() {
        var limit = new BigDecimal("9999999999999999.99");
        FinanceAmounts.requirePositive(limit);
        FinanceAmounts.requirePositive(new BigDecimal("0.010"));
        for (var value : List.of("0", "-1", "0.001", "10000000000000000.00", "1E+16")) {
            assertThatThrownBy(() -> FinanceAmounts.requirePositive(new BigDecimal(value))).isInstanceOf(BizException.class);
        }
        assertThat(FinanceAmounts.invoiceTotal("KP1", List.of(new InvoiceAllocation("KP1", "DD1", limit))))
                .isEqualByComparingTo(limit);
        var overflow = new InvoiceAllocation("KP1", "DD1", limit.add(new BigDecimal("0.01")));
        assertThatThrownBy(() -> FinanceAmounts.invoiceTotal("KP1", List.of(overflow)))
                .isInstanceOfSatisfying(BizException.class,
                        failure -> assertThat(failure.reason()).isEqualTo(FinanceError.AMOUNT_INVALID));
    }
}
