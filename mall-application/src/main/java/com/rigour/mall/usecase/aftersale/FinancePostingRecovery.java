package com.rigour.mall.usecase.aftersale;

import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.finance.returns.ReturnPostingTasks.PurchasedReceived;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.event.TransactionalEventListener;

/** 财务补偿适配器。沿用公共售后同一核收、库存复核和订单锁，不重放入库或模拟支付成功。 */
@Component
public class FinancePostingRecovery {
    private static final Logger LOG = LoggerFactory.getLogger(FinancePostingRecovery.class);
    private final OrderReturns accounts;
    private final AfterSaleFulfillment fulfillment;

    private final FinancePurchasePosting purchases;

    FinancePostingRecovery(OrderReturns accounts, AfterSaleFulfillment fulfillment, FinancePurchasePosting purchases) {
        this.accounts = accounts;
        this.fulfillment = fulfillment;
        this.purchases = purchases;
    }

    /** 仅在核收提交后尝试。异常不影响已提交的库存，定时任务仍按原售后单重查。 */
    @TransactionalEventListener
    public void received(PurchasedReceived event) {
        try {
            purchases.postMixed(event.orderNo(), event.afterSaleNo());
        } catch (BizException | DataAccessException | TransactionException failure) {
            LOG.warn("混合退货待补偿复核，售后单号 {}，异常 {}", event.afterSaleNo(), failure.getClass().getSimpleName());
        }
    }

    @Scheduled(initialDelay = 60000, fixedDelay = 60000)
    public void run() {
        for (var task : accounts.duePostings()) {
            try {
                if (!purchases.postMixed(task.orderNo(), task.afterSaleNo())) {
                    fulfillment.post(new AfterSaleFulfillment.Received(task.orderNo(), task.afterSaleNo()));
                }
                // 首次和人工清算均与入账同事务标记 POSTED。核收依据不足而未入账时仍需人工复核。
                if (accounts.resolve(task, "REVIEW") == 1) {
                    LOG.warn("退货清算缺少完整回库凭据，售后单号 {}", task.afterSaleNo());
                }
            } catch (BizException conflict) {
                if (accounts.resolve(task, "REVIEW") == 1) {
                    LOG.warn("退货清算需人工复核，售后单号 {}，状态 {}", task.afterSaleNo(), conflict.httpStatus());
                }
            } catch (DataAccessException | TransactionException error) {
                var state = task.retries() >= 4 ? "REVIEW" : "WAITING";
                if (accounts.resolve(task, state) == 1) {
                    LOG.error("退货清算重试，售后单号 {}，状态 {}，异常 {}", task.afterSaleNo(), state,
                            error.getClass().getSimpleName());
                }
            }
        }
    }
}
