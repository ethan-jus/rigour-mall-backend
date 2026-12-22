package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.CheckoutCredit;
import com.rigour.mall.credit.api.CreditConditions;
import com.rigour.mall.credit.api.CreditError;
import com.rigour.mall.credit.internal.model.CheckoutCreditReservation;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PrefixedId;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 由下单事务同时改变授信、预占记录和账期额度流水。 */
@Service
class DatabaseCheckoutCredit implements CheckoutCredit {
    private static final PrefixedId ORDER = new PrefixedId("DD");
    private final CheckoutCreditMapper mapper;
    private final IdGenerator ids;

    DatabaseCheckoutCredit(CheckoutCreditMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    @Override
    public List<CreditConditions> options(String clubCode) {
        return clubCode == null || clubCode.isBlank() ? List.of() : mapper.options(clubCode);
    }

    @Override
    public CreditConditions conditions(String clubCode, String termCode, boolean lock) {
        if (clubCode == null || clubCode.isBlank() || termCode == null || termCode.isBlank()) {
            return null;
        }
        if (lock && !TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("锁定账期额度前需要下单事务");
        }
        return mapper.conditions(clubCode, termCode, lock);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserve(CreditConditions conditions, String orderNo, BigDecimal amount) {
        // 新单同时把订单编号用作预占防重键，旧预占查询、释放仍按原号。
        if (ORDER.parse(orderNo).isEmpty()) {
            throw CreditError.CREDIT_ORDER_INVALID.exception();
        }
        if (conditions == null || conditions.accountId() <= 0 || conditions.clubCode() == null
                || conditions.clubCode().isBlank() || conditions.termCode() == null
                || conditions.termCode().isBlank() || conditions.templateCode() == null || conditions.templateCode().isBlank()) {
            throw CreditError.CREDIT_ACCOUNT_INCOMPLETE.exception();
        }
        if (amount == null || amount.signum() <= 0) {
            throw CreditError.RESERVATION_AMOUNT_INVALID.exception();
        }
        if (mapper.reserve(conditions.clubCode(), conditions.accountId(), amount) != 1) {
            throw CreditError.CREDIT_UNAVAILABLE.exception();
        }
        var reservation = new CheckoutCreditReservation(ids.nextId(), conditions.accountId(), conditions.clubCode(), orderNo, amount);
        if (mapper.insert(reservation) != 1
                || mapper.insertMovement(ids.nextId(), conditions.accountId(), conditions.clubCode(), orderNo, amount) != 1) {
            throw new IllegalStateException("账期预占记录写入不完整");
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockReservation(String orderNo, String clubCode, BigDecimal amount) {
        return mapper.lockReservation(orderNo, clubCode, amount) != null;
    }
}
