package com.rigour.mall.usecase.finance.returns;

import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.usecase.finance.returns.SalesReturns.Attempt;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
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
    private final StringRedisTemplate redis;
    private final Duration dispatchWindow;
    private volatile long cursor;

    RefundReconciliation(ObjectProvider<Channel> provider, OrderReturns tasks, SalesReturns sales,
                         StringRedisTemplate redis,
                         @Value("${mall.wechat.pay.request-timeout-seconds:10}") int timeoutSeconds) {
        this.provider = provider;
        this.tasks = tasks;
        this.sales = sales;
        this.redis = redis;
        this.dispatchWindow = Duration.ofSeconds(Math.max(15L, timeoutSeconds + 5L));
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
        long started = System.nanoTime();
        var receipt = channel.query(attempt);
        if (!matches(attempt, receipt)) return;
        if (receipt.state() == State.NOT_FOUND && "PENDING".equals(task.status())) {
            if (task.queryOnly()) {
                LOG.warn("退款历史已有渠道记录，本轮查无，保留查单且禁止再次投递，退款单号 {}，轮次 {}",
                        task.refundNo(), task.attemptNo());
                return;
            }
            if (!reserveDispatch(attempt, started)) return;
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

    /**
     * 同一 TK 同一轮只允许一个实例投递。查单和回调始终可用，只有明确未受理才占位。
     * 不主动删除占位，结果未知或进程中断时等它自然过期，再按原 TK 查单。
     * 从查单起计时，过慢的结果不再使用，留出至少一个请求超时窗口完成投递。
     */
    private boolean reserveDispatch(Attempt attempt, long started) {
        String key = "rigour:mall:finance:refund:dispatch:" + attempt.refundNo() + ":" + attempt.attemptNo();
        String owner = UUID.randomUUID().toString();
        var values = redis.opsForValue();
        if (!Boolean.TRUE.equals(values.setIfAbsent(key, owner, dispatchWindow.multipliedBy(2)))) {
            return false;
        }
        sales.verifyDispatch(attempt);
        if (!owner.equals(values.get(key)) || System.nanoTime() - started >= dispatchWindow.toNanos()) {
            LOG.warn("退款投递占位或查单已过期，保留原轮次待查，单号 {}，轮次 {}", attempt.refundNo(), attempt.attemptNo());
            return false;
        }
        return true;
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
