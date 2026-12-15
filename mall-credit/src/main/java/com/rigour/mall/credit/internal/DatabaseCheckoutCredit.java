package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.CheckoutCredit;
import com.rigour.mall.credit.api.CreditConditions;
import com.rigour.mall.credit.internal.model.CheckoutCreditReservation;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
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
    public CreditConditions conditions(long clubId, String clubCode, String termCode, boolean lock) {
        if (clubId <= 0 || clubCode == null || clubCode.isBlank() || termCode == null || termCode.isBlank()) {
            return null;
        }
        if (lock && !TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("锁定账期额度前需要下单事务");
        }
        return mapper.conditions(clubId, clubCode, termCode, lock);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserve(CreditConditions conditions, long orderId, String orderNo, BigDecimal amount) {
        if (amount.signum() <= 0) {
            throw BizException.badRequest("账期订单的额度预占金额必须大于零");
        }
        if (mapper.reserve(conditions.accountId(), amount) != 1) {
            throw BizException.stateConflict("俱乐部可用账期额度不足或账户已停用");
        }
        var reservation = new CheckoutCreditReservation(ids.nextId(), conditions.accountId(), orderId, orderNo, amount);
        if (mapper.insert(reservation) != 1
                || mapper.insertMovement(ids.nextId(), conditions.accountId(), orderId, orderNo, amount) != 1) {
            throw new IllegalStateException("账期预占记录写入不完整");
        }
    }
}
