package com.rigour.mall.credit.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.credit.api.AccountSettings.Mode;
import com.rigour.mall.credit.api.PaymentTerms.Change;
import com.rigour.mall.credit.api.PaymentTerms.Draft;
import com.rigour.mall.credit.internal.model.AccountPolicyRow;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 兼容旧配置只比较库内当前版本，不接受客户端自报的历史值。 */
class LegacyCashDiscountTest {
    @ParameterizedTest
    @ValueSource(strings = {"8.27", "0.99"})
    void reminderCanChangeWithoutRoundingExistingDiscount(String old) {
        var rules = mock(AccountRuleMapper.class);
        var ids = mock(IdGenerator.class);
        when(ids.nextId()).thenReturn(42L);
        var settings = new DatabaseAccountRuleSettings(rules, ids);
        var cash = new Draft("CASH", "现金", 0, true, true);
        var cod = new Draft("COD", "货到付款", 7, false, false);
        var change = new Change(7L, List.of(cash, cod), true, new BigDecimal(old + "0"),
                BigDecimal.TEN, BigDecimal.ZERO);
        when(rules.policy(true)).thenReturn(new AccountPolicyRow(7L, true, new BigDecimal(old),
                BigDecimal.TEN, 3, "CASH", "OVERDUE", true, 45, 60));
        when(rules.modes()).thenReturn(List.of(new Mode("CASH", "现金", 0, true, null),
                new Mode("COD", "货到付款", 7, false, "CT-COD")));
        when(rules.archive(42L, 7L)).thenReturn(1);
        when(rules.choose(change, "CASH", 18L)).thenReturn(1);
        settings.save(change, 18L);
        verify(rules).archive(42L, 7L);
        verify(rules).choose(change, "CASH", 18L);

        when(rules.policy(true)).thenReturn(new AccountPolicyRow(7L, false, new BigDecimal(old),
                BigDecimal.TEN, 3, "CASH", "OVERDUE", true, 45, 60));
        assertThatThrownBy(() -> settings.save(change, 18L)).isInstanceOf(BizException.class);

        var edited = new Change(7L, change.modes(), true, new BigDecimal("8.28"), BigDecimal.TEN, BigDecimal.ZERO);
        assertThatThrownBy(() -> settings.save(edited, 18L)).isInstanceOf(BizException.class);
    }
}
