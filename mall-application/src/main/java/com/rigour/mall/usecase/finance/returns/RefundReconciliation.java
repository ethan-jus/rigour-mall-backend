package com.rigour.mall.usecase.finance.returns;

import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.usecase.finance.returns.SalesReturns.Attempt;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 售后及已付款取消共用退款任务。只读查单优先于投递，断网不等于失败，支付适配器负责验签。 */
@Component
public class RefundReconciliation {
    public enum State { NOT_FOUND, UNKNOWN, PROCESSING, SUCCEEDED, FAILED }
    public record Receipt(Attempt attempt, State state, String reference, Instant occurredAt) {}

    /** NOT_FOUND 仅用于渠道确认本轮从未受理。投递必须以原 TK 幂等，重复请求不得再次出款。 */
    public interface Channel {
        Receipt query(Attempt attempt);
        Receipt submit(Attempt attempt);
    }

    private static final Logger LOG = LoggerFactory.getLogger(RefundReconciliation.class);
    private final ObjectProvider<Channel> provider;
    private final OrderReturns tasks;
    private final SalesReturns sales;
    private long cursor;

    RefundReconciliation(ObjectProvider<Channel> provider, OrderReturns tasks, SalesReturns sales) {
        this.provider = provider;
        this.tasks = tasks;
        this.sales = sales;
    }

    @Scheduled(initialDelay = 30000, fixedDelay = 30000)
    public void reconcile() {
        var channel = provider.getIfAvailable();
        if (channel == null) return;
        var batch = tasks.pendingRefunds(cursor);
        for (var task : batch) {
            try {
                process(channel, task);
            } catch (RuntimeException error) {
                LOG.warn("退款回查待重试，单号 {}，轮次 {}，异常 {}", task.refundNo(), task.attemptNo(),
                        error.getClass().getSimpleName());
            }
        }
        cursor = batch.size() < 32 ? 0 : batch.getLast().id();
    }

    private void process(Channel channel, OrderReturns.Dispatch task) {
        var attempt = new Attempt(task.orderNo(), task.refundNo(), task.paymentNo(), task.amount(), task.attemptNo());
        var receipt = channel.query(attempt);
        if (!matches(attempt, receipt)) return;
        if (receipt.state() == State.NOT_FOUND && "PENDING".equals(task.status())) {
            sales.verifyDispatch(attempt);
            receipt = channel.submit(attempt);
            if (!matches(attempt, receipt)) return;
        }
        switch (receipt.state()) {
            case SUCCEEDED -> sales.confirm(attempt, receipt.reference(), receipt.occurredAt());
            case FAILED -> sales.fail(attempt, receipt.reference(), receipt.occurredAt());
            case PROCESSING -> sales.processing(attempt, receipt.occurredAt());
            case NOT_FOUND, UNKNOWN -> LOG.warn("退款结果未确认，保留原轮次查单，退款单号 {}", task.refundNo());
        }
    }

    private static boolean matches(Attempt attempt, Receipt receipt) {
        if (receipt != null && receipt.state() != null && attempt.equals(receipt.attempt())) return true;
        LOG.error("退款渠道回执缺失或关联不一致，退款单号 {}", attempt.refundNo());
        return false;
    }
}
