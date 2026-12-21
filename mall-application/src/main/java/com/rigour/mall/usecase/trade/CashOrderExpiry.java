package com.rigour.mall.usecase.trade;

import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.OrderReceivables;
import com.rigour.mall.trade.api.ExpiringCash;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.time.LocalDateTime;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 扫描已过付款截止时间的正额现金单。仅无任何支付尝试可关，接入渠道后还须确认未扣款。 */
@Component
public class CashOrderExpiry {
    private static final Logger LOG = LoggerFactory.getLogger(CashOrderExpiry.class);
    private static final int BATCH = 50;
    private final ObjectProvider<Channel> channel;
    private final TradeOrderAdministration commands;
    private final TradeOrderReads orders;
    private final FinanceLedgers ledgers;
    private final OrderReceivables receivables;
    private final OrderOperatingPolicy policy;
    private final TransactionTemplate tx;
    private ExpiringCash cursor;
    private LocalDateTime cutoff;

    /** 由支付方按订单和价格版本幂等核实所有支付尝试。未关、已扣或结果不明均不得签发确认。 */
    @FunctionalInterface
    public interface Channel {
        Confirmation confirmClosedUnpaid(ExpiringCash candidate);
    }

    /** 渠道核验的同一订单版本和可回查凭据编号。 */
    public record Confirmation(ExpiringCash order, String reference) {}

    CashOrderExpiry(ObjectProvider<Channel> channel, TradeOrderAdministration commands, TradeOrderReads orders,
                    FinanceLedgers ledgers, OrderReceivables receivables, OrderOperatingPolicy policy,
                    PlatformTransactionManager transactions) {
        this.channel = channel;
        this.commands = commands;
        this.orders = orders;
        this.ledgers = ledgers;
        this.receivables = receivables;
        this.policy = policy;
        this.tx = new TransactionTemplate(transactions);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** 每轮限制查单量，游标到尾再从最早未处理的截止时刻重试。渠道访问在行锁事务外完成。 */
    @Scheduled(cron = "${mall.trade.cash.expiry.cron:0 * * * * *}")
    public synchronized void scan() {
        Channel gateway = channel.getIfAvailable();
        // 本轮只追到首批开始时已到期的订单。下一轮从头重试，单次失败不影响同批其他单。
        if (cursor == null) cutoff = commands.cashExpiryCutoff();
        var batch = commands.expiredCash(cursor, cutoff, BATCH);
        for (var item : batch) checkAndClose(gateway, item);
        cursor = batch.size() < BATCH ? null : batch.getLast();
    }

    /** 到期通知只提供定位信息，实时价格版本、金额、待支付状态和原截止时间全部重新查证。 */
    void onDeadline(String orderNo) {
        var item = commands.expiredCashOrder(orderNo);
        if (item != null) checkAndClose(channel.getIfAvailable(), item);
    }

    private void checkAndClose(Channel gateway, ExpiringCash item) {
        try {
            var ack = gateway == null ? null : gateway.confirmClosedUnpaid(item);
            if (gateway != null && (ack == null || !item.equals(ack.order()) || ack.reference() == null
                    || !ack.reference().matches("[a-zA-Z0-9._:-]{1,128}"))) {
                LOG.warn("超时订单缺少渠道未扣款确认，保留原状态，订单号={}", item.orderNo());
                return;
            }
            tx.executeWithoutResult(status -> closeIfUnchanged(item, ack == null ? null : ack.reference()));
        } catch (RuntimeException e) {
            LOG.warn("超时关单待重试，订单号={}，异常类型={}", item.orderNo(), e.getClass().getSimpleName());
        }
    }

    private void closeIfUnchanged(ExpiringCash candidate, String reference) {
        String no = candidate.orderNo();
        if (!Objects.equals(candidate.id(), commands.lockOrder(no))) return;
        var head = orders.find(no);
        if (head == null || head.version() != candidate.version() || head.workflowStatus() != OrderWorkflowStatus.PENDING_PAY
                || head.settlementMode() != OrderSettlementMode.CASH || head.paidAt() != null || head.closedAt() != null
                || head.completedAt() != null || !Objects.equals(head.pricingVersion(), candidate.pricingVersion())
                || !Objects.equals(head.payExpireAt(), candidate.deadline())
                || head.payableAmount().compareTo(candidate.payableAmount()) != 0) return;
        // 与原付款及手动取消共用锁顺序和财务校验，历史缺单、已有流水或发生履约时禁止推断未付。
        if (ledgers.receivableByOrder(no, true) == null || policy.hasSettlementActivity(head)) {
            LOG.warn("超时订单存在关联活动或缺少应收，保留原状态，订单号={}", no);
            return;
        }
        receivables.close(no, head.clubCode(), head.payableAmount(), null);
        commands.closeExpiredCash(candidate, reference);
    }
}
