package com.rigour.mall.usecase.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.InvoiceGroup;
import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.foundation.BizException;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 开票权限分组、资料边界、精确金额及历史空税率回归。 */
class InvoicePolicyTest {
    @Test
    void onlyPendingOrIssuedMayBeSearched() {
        assertThat(InvoicePolicy.menu(InvoiceStatus.ISSUED)).isEqualTo("invoiceDone");
        assertThat(InvoicePolicy.menu(InvoiceStatus.PENDING)).isEqualTo("invoicePending");
        assertThatThrownBy(() -> InvoicePolicy.menu(InvoiceStatus.NOT_APPLIED)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> InvoicePolicy.filter(InvoiceStatus.PENDING, "", "ALL", null)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> InvoicePolicy.filter(InvoiceStatus.ISSUED, "", null, "SPECIAL")).isInstanceOf(BizException.class);
    }

    @Test
    void validatesTextAndInvoiceTypes() {
        assertThat(InvoicePolicy.clean(" ", 1)).isNull();
        assertThat(InvoicePolicy.clean(" 票 ", 1)).isEqualTo("票");
        assertThatThrownBy(() -> InvoicePolicy.clean("票据", 1)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> InvoicePolicy.clean("票\n据", 3)).isInstanceOf(BizException.class);
        var valid = new InvoiceProfile("中式台球俱乐部", "91410300123456789X", "finance@example.test", "VAT_SPECIAL", "13%");
        assertThat(InvoicePolicy.validate(valid)).isEqualTo(valid);
        for (var profile : List.of(new InvoiceProfile(" ", null, null, "VAT_NORMAL", null),
                new InvoiceProfile("俱乐部", null, null, "VAT_SPECIAL", null),
                new InvoiceProfile("个人", null, "无效邮箱", "VAT_NORMAL", null))) {
            assertThatThrownBy(() -> InvoicePolicy.validate(profile)).isInstanceOf(BizException.class);
        }
    }

    @Test
    void totalsKeepCentsAndSeparateMissingRates() {
        var stats = InvoiceQueries.summarize(List.of(
                new InvoiceGroup("MERCHANT_ORDER", "13%", 2, new BigDecimal("200.90")),
                new InvoiceGroup("SUPPLIER_PAYABLE", "13%", 1, new BigDecimal("10.21")),
                new InvoiceGroup("MERCHANT_ORDER", null, 1, new BigDecimal("0.10"))));
        assertThat(stats.orderCount()).isEqualTo(3);
        assertThat(stats.supplierCount()).isEqualTo(1);
        assertThat(stats.totalAmount()).isEqualByComparingTo("211.21");
        assertThat(stats.taxRates()).containsExactlyInAnyOrder(new TaxRateCount("13%", 3), new TaxRateCount("—", 1));
    }
}
