package com.rigour.mall.contract.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.contract.api.ContractNumber;
import com.rigour.mall.contract.api.ContractTemplate;
import com.rigour.mall.contract.api.SignedCheckoutAgreement;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ContractNumberTest {
    private static final ContractTemplate TEMPLATE = new ContractTemplate(33, "CT-15", 1, 1, "瑞盖体育商城");
    private static final LocalDate DUE = LocalDate.of(2026, 12, 31);

    @Test
    void derivesAndParsesOnlyCanonicalNumbersWithinPositiveLongRange() {
        assertThat(ContractNumber.fromOrderId(1)).isEqualTo("HT1");
        assertThat(ContractNumber.orderId(ContractNumber.fromOrderId(Long.MAX_VALUE))).isEqualTo(Long.MAX_VALUE);
        assertThatIllegalArgumentException().isThrownBy(() -> ContractNumber.fromOrderId(0));
        assertThatIllegalArgumentException().isThrownBy(() -> ContractNumber.fromOrderId(-1));
        for (var no : new String[] {null, "", "HT", "HT0", "HT-1", "HT+1", "HT01", "ht1", "HT１",
                "HT1 ", "QA-1", "HT9223372036854775808"}) {
            assertThatThrownBy(() -> ContractNumber.orderId(no)).isInstanceOf(BizException.class);
        }
    }

    @Test
    void rejectsMismatchedOrderAndReceiptBeforeAnyWriteAndKeepsHistoricalReads() {
        var mapper = mock(CheckoutContractMapper.class);
        var contracts = new DatabaseCheckoutContracts(mapper, new IdGenerator(1));
        for (var no : new String[] {null, "QA-11", "DD011", "DD12", "DD11 ", "dd11"}) {
            assertThatThrownBy(() -> contracts.createSigned(TEMPLATE, no, "HT11", "CLUB", BigDecimal.ONE, 15, DUE, null, null, null))
                    .isInstanceOf(BizException.class).hasMessageContaining("销售订单");
        }
        var other = mock(SignedCheckoutAgreement.class);
        when(other.receiptMessage()).thenReturn("mall-credit-v1\nHT110\n");
        assertThatThrownBy(() -> contracts.createSigned(TEMPLATE, "DD11", "HT11", "CLUB", BigDecimal.ONE, 15, DUE, null, null, other))
                .isInstanceOf(BizException.class).hasMessageContaining("签署回执");
        verifyNoInteractions(mapper);
        assertThatThrownBy(() -> contracts.createSigned(TEMPLATE, "DD11", "HT11", "CLUB", BigDecimal.ONE, 15, DUE, null, null, null))
                .isInstanceOf(BizException.class).hasMessageContaining("签署回执");
        verifyNoInteractions(mapper);
        contracts.forBuyer("OLD-1", "CLUB", "USER");
        verify(mapper).forBuyer("OLD-1", "CLUB", "USER", false);
    }

    @Test
    void newTemplateProfileUsesTermIdIndependentOfProfileId() {
        assertThat(new TemplateManagementMapper.NewProfile(23, "MB42", "合同").code()).isEqualTo("MB42");
        for (var code : new String[] {null, "QA-TPL", "MB0", "MB01", "MB9223372036854775808"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new TemplateManagementMapper.NewProfile(23, code, "合同"));
        }
    }
}
