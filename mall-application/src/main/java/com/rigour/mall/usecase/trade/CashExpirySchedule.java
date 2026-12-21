package com.rigour.mall.usecase.trade;

import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderSubmissionReceipt;
import java.time.ZoneOffset;
import java.util.concurrent.Semaphore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** 事务提交后按单定时唤醒。已提交的订单和截止时间是持久依据，调度失败或进程重启由数据库回扫恢复。 */
@Component
@ConditionalOnProperty(name = "mall.scheduling.enabled", havingValue = "true", matchIfMissing = true)
final class CashExpirySchedule {
    private static final Logger LOG = LoggerFactory.getLogger(CashExpirySchedule.class);
    private final ObjectProvider<TaskScheduler> schedulers;
    private final CashOrderExpiry expiry;
    private final boolean enabled;
    // 限制单实例内待执行的定时任务，超出容量的订单仍按原周期扫描。
    private final Semaphore slots = new Semaphore(10000);

    CashExpirySchedule(ObjectProvider<TaskScheduler> schedulers, CashOrderExpiry expiry,
                       @Value("${mall.trade.cash.expiry.cron:0 * * * * *}") String cron) {
        this.schedulers = schedulers;
        this.expiry = expiry;
        this.enabled = !"-".equals(cron);
    }

    @TransactionalEventListener
    public void committed(OrderSubmissionReceipt receipt) {
        if (!enabled || receipt.settlementMode() != OrderSettlementMode.CASH
                || receipt.paymentDeadlineAt() == null || receipt.payableAmount().signum() <= 0) return;
        String no = receipt.orderNo();
        if (!slots.tryAcquire()) {
            LOG.warn("关单定时任务已满，转由扫描处理，订单号={}", no);
            return;
        }
        try {
            // 付款在截止时刻仍有效，稍后唤醒。数据库时间和冻结期限决定是否可关。
            var when = receipt.paymentDeadlineAt().toInstant(ZoneOffset.UTC).plusMillis(1);
            schedulers.getObject().schedule(() -> wake(no), when);
        } catch (RuntimeException error) {
            slots.release();
            LOG.warn("关单任务投递失败，转由扫描处理，订单号={}，异常类型={}", no, error.getClass().getSimpleName());
        }
    }

    private void wake(String no) {
        try {
            expiry.onDeadline(no);
        } catch (RuntimeException error) {
            LOG.warn("关单任务执行失败，转由扫描处理，订单号={}，异常类型={}", no, error.getClass().getSimpleName());
        } finally {
            slots.release();
        }
    }
}
