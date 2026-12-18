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
        if (!validNewOrder(orderNo)) {
            throw BizException.stateConflict("授信预占的销售订单编号无效，请重新确认订单");
        }
        if (conditions == null || conditions.accountId() <= 0 || conditions.termCode() == null
                || conditions.termCode().isBlank() || conditions.templateCode() == null || conditions.templateCode().isBlank()) {
            throw BizException.stateConflict("授信账户、账期档位或合同模板缺失，请重新确认订单");
        }
        if (amount == null || amount.signum() <= 0) {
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

    /** 新单预占同时把订单编号作为 RESERVE 防重键，历史占额查询及释放仍按原单号。 */
    private static boolean validNewOrder(String orderNo) {
        if (orderNo == null || !orderNo.startsWith("DD")) return false;
        try {
            long id = Long.parseLong(orderNo, 2, orderNo.length(), 10);
            return id > 0 && ("DD" + id).equals(orderNo);
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockReservation(String orderNo, String clubCode, BigDecimal amount) {
        return mapper.lockReservation(orderNo, clubCode, amount) != null;
    }
}
