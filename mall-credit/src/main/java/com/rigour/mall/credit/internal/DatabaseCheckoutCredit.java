package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.CheckoutCredit;
import com.rigour.mall.credit.api.CreditConditions;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 新单只读档位与独立停用状态。历史预占只供旧单放行核验。 */
@Service
class DatabaseCheckoutCredit implements CheckoutCredit {
    private final CheckoutCreditMapper mapper;

    DatabaseCheckoutCredit(CheckoutCreditMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<CreditConditions> options(String clubCode) {
        if (clubCode == null || clubCode.isBlank()) return List.of();
        return mapper.options(clubCode);
    }

    @Override
    public CreditConditions conditions(String clubCode, String termCode, boolean lock) {
        if (clubCode == null || clubCode.isBlank() || termCode == null || termCode.isBlank()) {
            return null;
        }
        if (lock && !TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("锁定账期档位前需要下单事务");
        }
        return mapper.conditions(clubCode, termCode, lock);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockReservation(String orderNo, String clubCode, BigDecimal amount) {
        return mapper.lockReservation(orderNo, clubCode, amount) != null;
    }
}
