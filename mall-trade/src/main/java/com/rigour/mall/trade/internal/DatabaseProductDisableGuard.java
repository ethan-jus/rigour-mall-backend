package com.rigour.mall.trade.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.TradeProductDisableGuard;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
class DatabaseProductDisableGuard implements TradeProductDisableGuard {
    private final ProductDisableMapper mapper;

    DatabaseProductDisableGuard(ProductDisableMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean hasPendingCashOrder(String productCode) {
        if (productCode == null || productCode.isBlank() || !productCode.equals(productCode.strip())
                || productCode.codePointCount(0, productCode.length()) > 64) {
            throw BizException.badRequest("productCode", "请使用有效的商品主档编码");
        }
        return mapper.pendingCashPurchase(productCode);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireNoPendingCashOrder(String productCode) {
        // 下单提交共享锁定商品主档，停用须独占同一行。等锁后按最新已提交数据复查，避免沿用旧快照或锁住无关订单。
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                        TransactionDefinition.ISOLATION_READ_COMMITTED)) {
            throw new IllegalStateException("商品停用须在显式 READ_COMMITTED 写事务内锁定主档后重新校验");
        }
        if (hasPendingCashOrder(productCode)) {
            throw BizException.stateConflict("该商品存在待支付的现金订单，暂不能停用");
        }
    }
}
