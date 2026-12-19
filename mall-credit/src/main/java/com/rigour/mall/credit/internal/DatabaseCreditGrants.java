package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.CreditGrants;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.foundation.BizException;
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
            throw BizException.badRequest("请核实授信俱乐部编号和审批人员");
        }
        var amount = approvedLimit == null ? terms.checkoutPolicy(true).accountLimit() : approvedLimit;
        DatabaseAccountRuleSettings.validateLimit(amount);
        try {
            mapper.open(ids.nextId(), clubCode, amount, actorId);
            return amount;
        } catch (DuplicateKeyException duplicate) {
            throw BizException.stateConflict("授信账户已存在或开户记录冲突，请核对原账户");
        }
    }
}
