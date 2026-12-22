package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.catalog.api.SaleError;
import com.rigour.mall.contract.api.ContractError;
import com.rigour.mall.credit.api.CreditError;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.BusinessError;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.hawk.api.HawkError;
import com.rigour.mall.identity.api.CustomerError;
import com.rigour.mall.trade.api.TradeError;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 编号属于对外契约，跨业务域查重，并检查旧分类、字段路径和动态中文说明。 */
class BusinessErrorTest {
    @Test
    void assignedReasonNumbersAreUniqueAndIndependentOfDeclarationOrder() {
        Set<String> numbers = new HashSet<>();
        check(numbers, "71", TradeError.values());
        check(numbers, "72", FinanceError.values());
        check(numbers, "73", SaleError.values());
        check(numbers, "74", ContractError.values());
        check(numbers, "75", CreditError.values());
        check(numbers, "76", CustomerError.values());
        check(numbers, "77", HawkError.values());
    }

    private static void check(Set<String> numbers, String prefix, BusinessError[] reasons) {
        assertThat(reasons).isNotEmpty();
        for (BusinessError reason : reasons) {
            assertThat(reason.number()).as(reason.name()).matches(prefix + "[0-9]{6}");
            assertThat(numbers.add(reason.number())).as("重复编号 %s %s", reason.number(), reason.name()).isTrue();
            assertThat(reason.name()).matches("[A-Z][A-Z0-9_]*");
            assertThat(reason.detail()).containsPattern("[一-龥]");
            var ex = reason.exception();
            assertThat(ex.reason()).isSameAs(reason);
            assertThat(ex.errorCode()).isEqualTo(reason.code());
            assertThat(ex.httpStatus()).isEqualTo(reason.code().httpStatus());
            assertThat(ex.getMessage()).isEqualTo(reason.detail());
        }
    }

    @Test
    void fieldIssueCarriesItsLocationAndKeepsExistingErrorCategory() {
        var error = CreditError.TERM_DAYS_REQUIRED.row("modes[1].days", "第 2 个支付档位");
        assertThat(error).isInstanceOf(BizException.InvalidField.class);
        assertThat(((BizException.InvalidField) error).field()).isEqualTo("modes[1].days");
        assertThat(error.getMessage()).isEqualTo("第 2 个支付档位须填写账期天数");
        assertThat(error.reason()).isSameAs(CreditError.TERM_DAYS_REQUIRED);
        assertThat(error.errorCode()).isSameAs(ErrorCode.INVALID_PARAMETER);
        assertThat(BizException.badRequest("旧接口").reason()).isNull();
    }
}
