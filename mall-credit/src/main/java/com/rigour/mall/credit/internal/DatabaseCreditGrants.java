package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.CreditError;
import com.rigour.mall.credit.api.CreditGrants;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 开户仅执行插入，使用唯一俱乐部编号防止并发或重复审批覆盖原额度和占用。 */
@Service
class DatabaseCreditGrants implements CreditGrants {
    private final AccountRuleMapper mapper;
    private final PaymentTerms terms;
    private final IdGenerator ids;

    DatabaseCreditGrants(AccountRuleMapper mapper, PaymentTerms terms, IdGenerator ids) {
        this.mapper = mapper;
        this.terms = terms;
        this.ids = ids;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public BigDecimal openApproved(String clubCode, BigDecimal approvedLimit, long actorId) {
        if (actorId <= 0 || clubCode == null || clubCode.isBlank() || clubCode.length() > 64
                || !clubCode.equals(clubCode.strip())) {
            throw CreditError.GRANT_PARTIES_INVALID.exception();
        }
        var amount = approvedLimit == null ? terms.checkoutPolicy(true).accountLimit() : approvedLimit;
        DatabaseAccountRuleSettings.validateLimit(amount);
        try {
            mapper.open(ids.nextId(), clubCode, amount, actorId);
            return amount;
        } catch (DuplicateKeyException duplicate) {
            throw CreditError.GRANT_ALREADY_EXISTS.exception();
        }
    }
}
