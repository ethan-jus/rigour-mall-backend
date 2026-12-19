package com.rigour.mall.usecase.trade;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 扫描已提交的仓储待推请求。游标只影响扫描顺序，重启后可从头恢复。 */
@Component
class OrderFulfillmentRecovery {
    private static final Logger LOG = LoggerFactory.getLogger(OrderFulfillmentRecovery.class);
    private static final int BATCH = 50;
    private static final Duration CONFLICT_DELAY = Duration.ofMinutes(1);
    // 仅单线程扫描器访问。待推事实始终保存在数据库，实例重启或切换后仍由订单锁与原请求键防重。
    private final Map<String, Instant> retryAfter = new HashMap<>();
    private final TradeOrderAdministration orders;
    private final ObjectProvider<OrderFulfillment> warehouse;
    private final OrderFulfillmentDispatcher dispatcher;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("order-fulfillment").daemon(true).factory());
    private Future<?> running;
    private String after;
    private boolean waiting;

    OrderFulfillmentRecovery(TradeOrderAdministration orders, ObjectProvider<OrderFulfillment> warehouse,
                             OrderFulfillmentDispatcher dispatcher) {
        this.orders = orders;
        this.warehouse = warehouse;
        this.dispatcher = dispatcher;
    }

    /** 仓库慢响应时不阻塞支付、签约调度，也不堆积下一轮任务。 */
    @Scheduled(cron = "${mall.trade.fulfillment.cron:*/5 * * * * *}")
    public synchronized void retry() {
        if (worker.isShutdown() || (running != null && !running.isDone())) return;
        running = worker.submit(() -> {
            try {
                scan();
            } catch (RuntimeException ex) {
                LOG.warn("仓储履约待推扫描失败，下轮重试，异常类型={}", ex.getClass().getSimpleName());
            }
        });
    }

    void scan() {
        scan(Instant.now());
    }

    void scan(Instant now) {
        retryAfter.values().removeIf(at -> !at.isAfter(now));
        if (warehouse.getIfAvailable() == null) {
            if (!waiting) LOG.info("仓储接单服务未接入，订单放行照常，保留待推请求");
            waiting = true;
            return;
        }
        waiting = false;
        var numbers = orders.pendingFulfillments(after, BATCH);
        for (String no : numbers) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            if (retryAfter.containsKey(no)) {
                continue;
            }
            try {
                if (dispatcher.dispatch(no)) {
                    LOG.info("createFulfillment 接单结果已提交，订单号={}，请求键=release-{}", no, no);
                }
            } catch (RuntimeException ex) {
                // 停用仓等状态冲突不会随轮询自行修复。仅降低该单重试频率，不换仓或改键，不延误其他单及瞬时故障。
                if (ex instanceof BizException biz && biz.errorCode() == ErrorCode.STATE_CONFLICT) {
                    retryAfter.put(no, now.plus(CONFLICT_DELAY));
                    LOG.warn("仓储履约状态冲突，保留原仓分配，订单号={}，请求键=release-{}，下次重试不早于={}",
                            no, no, retryAfter.get(no));
                } else {
                    LOG.warn("仓储履约未确认，保留待推请求，订单号={}，请求键=release-{}，异常类型={}",
                            no, no, ex.getClass().getSimpleName());
                }
            }
        }
        // 即使整页失败也前进，避免前 50 笔异常订单阻塞后续订单。
        after = numbers.size() < BATCH ? null : numbers.getLast();
    }

    @PreDestroy
    synchronized void stop() {
        worker.shutdownNow();
    }
}
