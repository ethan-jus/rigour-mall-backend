package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 以会员主档为身份事实来源，并提供订单提交所需的行级锁。 */
@Service
class DatabaseCheckoutBuyers implements CheckoutBuyerReads {
    private final CheckoutBuyerMapper buyers;

    DatabaseCheckoutBuyers(CheckoutBuyerMapper buyers) {
        this.buyers = buyers;
    }

    @Override
    public CheckoutBuyer findActiveBuyer(long userId) {
        return buyers.activeBuyer(userId, false);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public CheckoutBuyer lockActiveBuyer(long userId) {
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("下单会员锁需要可写事务");
        }
        return buyers.activeBuyer(userId, true);
    }
}
