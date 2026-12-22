package com.rigour.mall.usecase.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.InvoiceGroup;
import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.dictionary.DictOption;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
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
        assertThat(InvoicePolicy.clean(" ", 1, "title", "发票抬头")).isNull();
        assertThat(InvoicePolicy.clean(" 票 ", 1, "title", "发票抬头")).isEqualTo("票");
        assertThatThrownBy(() -> InvoicePolicy.clean("票据", 1, "title", "发票抬头")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> InvoicePolicy.clean("票\n据", 3, "title", "发票抬头")).isInstanceOf(BizException.class);
        var valid = new InvoiceProfile("中式台球俱乐部", "91410300123456789X", "finance@example.test", "VAT_SPECIAL", "13%");
        assertThat(InvoicePolicy.validate(valid)).isEqualTo(valid);
        for (var profile : List.of(new InvoiceProfile(" ", null, null, "VAT_NORMAL", null),
                new InvoiceProfile("俱乐部", null, null, "VAT_SPECIAL", null),
                new InvoiceProfile("个人", null, "无效邮箱", "VAT_NORMAL", null))) {
            assertThatThrownBy(() -> InvoicePolicy.validate(profile)).isInstanceOf(BizException.class);
        }
    }

    @Test
    void checksNewLengthsAndKeepsTaxNumberBoundaries() {
        String title = "票".repeat(100);
        String email = "a".repeat(116) + "@b.c";
        for (int n : List.of(8, 32)) {
            var profile = new InvoiceProfile(title, "x".repeat(n), email, "VAT_SPECIAL", null);
            InvoicePolicy.checkLengths(InvoicePolicy.validate(profile), null);
        }
        InvoicePolicy.checkLengths(InvoicePolicy.validate(new InvoiceProfile("票".repeat(99),
                "AB123456", email, "VAT_SPECIAL", null)), null);
        for (String invalid : List.of("A-123456", "A 123456", "A中123456")) {
            assertThatThrownBy(() -> InvoicePolicy.validate(
                    new InvoiceProfile(title, invalid, email, "VAT_SPECIAL", null)))
                    .isInstanceOf(BizException.class);
        }
        for (int n : List.of(7, 33)) {
            var profile = new InvoiceProfile(title, "x".repeat(n), email, "VAT_SPECIAL", null);
            assertThatThrownBy(() -> InvoicePolicy.validate(profile)).isInstanceOf(BizException.class);
        }
        for (int n : List.of(101, 128, 129)) {
            var profile = new InvoiceProfile("票".repeat(n), null, email, "VAT_NORMAL", null);
            assertThatThrownBy(() -> InvoicePolicy.checkLengths(InvoicePolicy.validate(profile), null))
                    .isInstanceOf(BizException.class);
        }
        for (int n : List.of(121, 128, 129)) {
            var profile = new InvoiceProfile(title, null, "x".repeat(n - email.length()) + email, "VAT_NORMAL", null);
            assertThatThrownBy(() -> InvoicePolicy.checkLengths(InvoicePolicy.validate(profile), null))
                    .isInstanceOf(BizException.class);
        }
    }

    @Test
    void supplierCodeMustResolveToOneSupportedFinanceType() {
        var supplier = List.of(new DictOption("LOCAL", "普票", 1, true, null),
                new DictOption("增值税专用发票", "进项专票", 2, true, null));
        var normal = new DictOption("VAT_NORMAL", "普票", 1, true, null);
        var special = new DictOption("VAT_SPECIAL", "增值税专用发票", 2, true, null);
        var groups = Map.of("invoice_type", supplier, "finance_invoice_type", List.of(normal, special));
        assertThat(InvoicePolicy.supplierType("LOCAL", groups)).isEqualTo("VAT_NORMAL");
        assertThat(InvoicePolicy.supplierType("增值税专用发票", groups)).isEqualTo("VAT_SPECIAL");
        assertThat(InvoicePolicy.supplierType("VAT_SPECIAL", groups)).isEqualTo("VAT_SPECIAL");
        assertThatThrownBy(() -> InvoicePolicy.supplierType("UNKNOWN", groups)).isInstanceOf(BizException.class);
        var ambiguous = List.of(normal, new DictOption("VAT_SPECIAL", "普票", 2, true, null));
        var unsupported = List.of(new DictOption("OTHER", "普票", 1, true, null));
        for (var target : List.of(ambiguous, unsupported, List.of(special))) {
            assertThatThrownBy(() -> InvoicePolicy.supplierType("LOCAL",
                    Map.of("invoice_type", supplier, "finance_invoice_type", target))).isInstanceOf(BizException.class);
        }
    }

    @Test
    void totalsKeepCentsAndDefaultMissingRatesToZero() {
        var groups = List.of(
                new InvoiceGroup("MERCHANT_ORDER", "13%", 2, new BigDecimal("200.90")),
                new InvoiceGroup("SUPPLIER_PAYABLE", "13%", 1, new BigDecimal("10.21")),
                new InvoiceGroup("MERCHANT_ORDER", null, 1, new BigDecimal("0.10")));
        var stats = InvoiceQueries.summarize(groups, null);
        assertThat(stats.orderCount()).isEqualTo(3);
        assertThat(stats.supplierCount()).isEqualTo(1);
        assertThat(stats.totalAmount()).isEqualByComparingTo("211.21");
        var supplier = InvoiceQueries.summarize(groups, "SUPPLIER_PAYABLE");
        assertThat(supplier.orderCount()).isEqualTo(3);
        assertThat(supplier.supplierCount()).isOne();
        assertThat(supplier.totalAmount()).isEqualByComparingTo("10.21");
        assertThat(supplier.taxRates()).containsExactly(new TaxRateCount("13%", 1));
        assertThat(stats.taxRates()).containsExactlyInAnyOrder(new TaxRateCount("13%", 3), new TaxRateCount("0%", 1));
    }

    @Test
    void combinesMissingAndExplicitZeroWithoutChangingHistoricalRateLabels() {
        var groups = List.of(new InvoiceGroup("MERCHANT_ORDER", "0%", 1, BigDecimal.ONE),
                new InvoiceGroup("MERCHANT_ORDER", null, 2, BigDecimal.TEN),
                new InvoiceGroup("SUPPLIER_PAYABLE", " ", 1, BigDecimal.ONE),
                new InvoiceGroup("SUPPLIER_PAYABLE", "—", 1, BigDecimal.ONE),
                new InvoiceGroup("SUPPLIER_PAYABLE", "免税", 1, BigDecimal.ONE));
        assertThat(InvoiceQueries.summarize(groups, null).taxRates()).containsExactlyInAnyOrder(
                new TaxRateCount("0%", 5), new TaxRateCount("免税", 1));
        assertThat(InvoiceQueries.summarize(groups, "MERCHANT_ORDER").taxRates())
                .containsExactly(new TaxRateCount("0%", 3));
        assertThat(InvoiceQueries.summarize(List.of(), null).taxRates()).isEmpty();
    }
}
