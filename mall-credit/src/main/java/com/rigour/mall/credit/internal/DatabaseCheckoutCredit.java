package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.CheckoutCredit;
import com.rigour.mall.credit.api.CreditConditions;
import com.rigour.mall.credit.internal.model.CheckoutCreditReservation;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 由下单事务同时改变授信、预占记录和账期额度流水。 */
@Service
class DatabaseCheckoutCredit implements CheckoutCredit {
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
        if (amount.signum() <= 0) {
            throw BizException.badRequest("账期订单的额度预占金额必须大于零");
        }
        if (mapper.reserve(conditions.accountId(), amount) != 1) {
            throw BizException.stateConflict("俱乐部额度不足或账期账户已停用，请更换支付方式或联系管理员");
        }
        var reservation = new CheckoutCreditReservation(ids.nextId(), conditions.accountId(), orderNo, amount);
        if (mapper.insert(reservation) != 1
                || mapper.insertMovement(ids.nextId(), conditions.accountId(), orderNo, amount) != 1) {
            throw new IllegalStateException("账期预占记录写入不完整");
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockReservation(String orderNo, String clubCode, BigDecimal amount) {
        return mapper.lockReservation(orderNo, clubCode, amount) != null;
    }
}
