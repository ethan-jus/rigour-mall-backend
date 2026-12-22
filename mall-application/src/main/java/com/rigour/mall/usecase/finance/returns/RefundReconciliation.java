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

    /** 退款回调触发的单笔核对：只查单并复用受保护结果转换，不投递新轮次，重复回调幂等。 */
    public void reconcileRefund(String orderNo, String refundNo) {
        var channel = provider.getIfAvailable();
        if (channel == null) {
            LOG.warn("退款渠道未启用，跳过回调核对，退款单号 {}", refundNo);
            return;
        }
        if (orderNo == null || orderNo.isBlank() || refundNo == null || refundNo.isBlank()) {
            return;
        }
        var entry = tasks.entries(orderNo).stream()
                .filter(e -> refundNo.equals(e.refundNo())).findFirst().orElse(null);
        if (entry == null) {
            LOG.warn("退款回调未找到退款记录，退款单号 {}", refundNo);
            return;
        }
        if (!"PENDING".equals(entry.status()) || "SUCCEEDED".equals(entry.refundStatus())) {
            return;
        }
        if (entry.paymentNo() == null || entry.amount() == null || entry.amount().signum() <= 0) {
            LOG.warn("退款记录缺少支付凭据，退款单号 {}", refundNo);
            return;
        }
        int attemptNo = entry.attemptNo() == null ? 1 : entry.attemptNo();
        var attempt = new Attempt(orderNo, refundNo, entry.paymentNo(), entry.amount(), attemptNo);
        var receipt = channel.query(attempt);
        if (!matches(attempt, receipt)) return;
        switch (receipt.state()) {
            case SUCCEEDED -> sales.confirm(attempt, receipt.reference(), receipt.occurredAt());
            case FAILED -> sales.fail(attempt, receipt.reference(), receipt.occurredAt());
            case PROCESSING -> sales.processing(attempt, receipt.occurredAt());
            case NOT_FOUND, UNKNOWN -> LOG.warn("退款回调核对结果未确认，退款单号 {}", refundNo);
        }
    }

    private static boolean matches(Attempt attempt, Receipt receipt) {
        // 渠道可能把 90.00 返回为 90。仍须精确到分，保留原任务的订单、支付、退款及轮次校验。
        var actual = receipt == null ? null : receipt.attempt();
        if (actual != null && receipt.state() != null && attempt.attemptNo() == actual.attemptNo()
                && attempt.orderNo().equals(actual.orderNo()) && attempt.refundNo().equals(actual.refundNo())
                && attempt.paymentNo().equals(actual.paymentNo()) && actual.amount() != null
                && actual.amount().scale() <= 2 && actual.amount().signum() > 0
                && attempt.amount().compareTo(actual.amount()) == 0) return true;
        LOG.error("退款渠道回执缺失或关联不一致，退款单号 {}", attempt.refundNo());
        return false;
    }
}
