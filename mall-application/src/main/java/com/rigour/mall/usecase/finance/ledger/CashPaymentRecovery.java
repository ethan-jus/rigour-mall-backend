package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.ledger.CashPaymentCandidate;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.usecase.trade.OrderFulfillmentRelease;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 支付通知补偿。默认关闭，启用时必须显式指定固定 UTC 起点，重启时仍按原起点重查遗漏流水。 */
@Component
@ConditionalOnProperty(name = "mall.finance.cash.recovery.enabled", havingValue = "true")
public class CashPaymentRecovery {
    private static final Logger LOG = LoggerFactory.getLogger(CashPaymentRecovery.class);
    private static final int BATCH = 50;
    private final FinanceLedgers finance;
    private final TradeOrderReads orders;
    private final CashPaymentSettlement settlement;
    private final OrderFulfillmentRelease release;
    private final ClosedCashPaymentMapper closed;
    private final LocalDateTime since;
    private CashPaymentCandidate closedAfter;
    private CashPaymentCandidate after;

    CashPaymentRecovery(FinanceLedgers finance, TradeOrderReads orders, CashPaymentSettlement settlement,
                        OrderFulfillmentRelease release, ClosedCashPaymentMapper closed,
                        @Value("${mall.finance.cash.recovery.since}") String since) {
        this.finance = finance;
        this.orders = orders;
        this.closed = closed;
        this.release = release;
        this.settlement = settlement;
        this.since = LocalDateTime.ofInstant(Instant.parse(since), ZoneOffset.UTC);
    }

    /** 逐笔独立事务，单笔异常不阻塞后续；扫描到尾后从固定起点重试迟到及异常回执。 */
    @Scheduled(fixedDelay = 10000)
    public void retry() {
        var payments = finance.pendingCash(since, after, BATCH);
        if (payments.isEmpty()) {
            after = null;
            return;
        }
        var numbers = payments.stream().map(CashPaymentCandidate::orderNo).distinct().toList();
        var candidates = orders.heads(numbers).stream()
                .filter(o -> o.settlementMode() == OrderSettlementMode.CASH
                        && o.createdAt() != null && !o.createdAt().isBefore(since))
                .collect(Collectors.toMap(OrderHead::orderNo, o -> o));
        for (var payment : payments) {
            var order = candidates.get(payment.orderNo());
            if (order == null) continue;
            try {
                if (order.workflowStatus() == OrderWorkflowStatus.PENDING_PAY) {
                    release.releaseCash(payment.orderNo(), payment.transactionNo());
                } else if (order.paymentStage() == OrderPaymentStage.RELEASED) {
                    settlement.settle(payment.orderNo(), payment.transactionNo());
                }
            } catch (BizException ex) {
                LOG.warn("现金到账待核对，订单号={}，原因={}", payment.orderNo(), ex.getMessage());
            } catch (RuntimeException ex) {
                LOG.error("现金到账补偿失败，下轮重试，订单号={}，异常类型={}", payment.orderNo(), ex.getClass().getSimpleName());
            }
        }
        after = payments.size() < BATCH ? null : payments.getLast();
    }

    /** 独立游标避免待核销队列堵塞关单核对。已成功留痕的流水由查询直接排除。 */
    @Scheduled(fixedDelay = 10000)
    public void reviewClosed() {
        var payments = closed.pending(since, closedAfter, BATCH);
        for (var payment : payments) {
            try {
                release.reviewClosedCash(payment.orderNo(), payment.transactionNo());
            } catch (BizException ex) {
                LOG.warn("关单后到账待核对，订单号={}，原因={}", payment.orderNo(), ex.getMessage());
            } catch (RuntimeException ex) {
                LOG.error("关单后到账核对失败，下轮重试，订单号={}，异常类型={}", payment.orderNo(), ex.getClass().getSimpleName());
            }
        }
        closedAfter = payments.size() < BATCH ? null : payments.getLast();
    }
}
