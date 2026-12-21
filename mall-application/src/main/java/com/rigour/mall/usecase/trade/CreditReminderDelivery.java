package com.rigour.mall.usecase.trade;

import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.OrderReceivableFact;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.OpenReceivable;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CreditEvidence;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 已放行账期单的到期提醒。真实通道未注册时不写送达结果，也不擅自发送短信。 */
@Component
public class CreditReminderDelivery {
    public record Notice(String key, String userNo, String orderNo, LocalDate dueDate) {}
    public record Delivered(String key, String receiptNo) {}

    /** 通道须按 key 查重，仅完成送达后返回同键回执，超时后重查同一键。 */
    public interface Channel {
        Delivered deliver(Notice notice);
    }

    private static final Logger LOG = LoggerFactory.getLogger(CreditReminderDelivery.class);
    private static final String ACTION = "CREDIT_DUE_NOTICE";
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private final ObjectProvider<Channel> provider;
    private final PaymentTerms terms;
    private final FinanceLedgers ledgers;
    private final TradeOrderReads orders;
    private final CreditEvidence contracts;
    private final OrderFinanceReads finance;
    private final AdminOrderIdempotency receipts;
    private final TransactionTemplate tx;
    private Long before;

    CreditReminderDelivery(ObjectProvider<Channel> provider, PaymentTerms terms, FinanceLedgers ledgers,
            TradeOrderReads orders, CreditEvidence contracts, OrderFinanceReads finance,
            AdminOrderIdempotency receipts, PlatformTransactionManager transactions) {
        this.provider = provider;
        this.terms = terms;
        this.ledgers = ledgers;
        this.orders = orders;
        this.contracts = contracts;
        this.finance = finance;
        this.receipts = receipts;
        this.tx = new TransactionTemplate(transactions);
    }

    static LocalDate firstDate(OrderHead order, LocalDate due, int days) {
        var created = order.createdAt().atOffset(ZoneOffset.UTC).atZoneSameInstant(BEIJING).toLocalDate();
        var first = due.minusDays(days);
        return first.isBefore(created) ? created : first;
    }

    @Scheduled(initialDelay = 120000, fixedDelay = 30000)
    public void scan() {
        var channel = provider.getIfAvailable();
        if (channel == null) return;
        var page = ledgers.outstanding(null, before, 100);
        before = page.size() < 100 ? null : page.getLast().id();
        var today = LocalDate.now(BEIJING);
        int days = terms.checkoutPolicy(false).remindDays();
        var numbers = page.stream().filter(r -> r.open() && r.unpaid().signum() > 0 && r.dueDate() != null
                && !today.isAfter(r.dueDate()) && !r.dueDate().isAfter(today.plusDays(days)))
                .map(OpenReceivable::orderNo).toList();
        if (numbers.isEmpty()) return;
        var heads = orders.heads(numbers).stream().filter(h -> h.settlementMode() == OrderSettlementMode.CREDIT
                && h.paymentStage() == OrderPaymentStage.RELEASED && h.closedAt() == null
                && h.workflowStatus() != OrderWorkflowStatus.CLOSED && h.workflowStatus() != OrderWorkflowStatus.CANCELLED
                && h.workflowStatus() != OrderWorkflowStatus.PENDING_SIGN && h.workflowStatus() != OrderWorkflowStatus.PENDING_PAY)
                .toList();
        if (heads.isEmpty()) return;
        var scope = heads.stream().collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        var bills = finance.receivablesOnPage(scope).stream().collect(Collectors.toMap(OrderReceivableFact::orderId, Function.identity()));
        var signed = contracts.load(heads, false);
        var warnings = OrderPaymentWarnings.onPage(finance, ledgers, scope);
        for (var head : heads) {
            try {
                var bill = bills.get(head.id());
                if (bill == null || bill.dueDate() == null || today.isAfter(bill.dueDate())
                        || !("OPEN".equals(bill.status()) || "PARTIAL_PAID".equals(bill.status()))
                        || bill.receivableAmount().subtract(bill.adjustedAmount()).compareTo(bill.receivedAmount()) <= 0
                        || OrderPaymentMatch.paymentStatus(head.settlementMode(), head.paymentStage(), head.paidAt(),
                                false, bill, head.payableAmount()) != OrderPaymentStatus.UNPAID
                        || warnings.describe(head, "UNPAID", bill, signed) != null
                        || today.isBefore(firstDate(head, bill.dueDate(), days))) continue;
                deliver(channel, new Notice(head.orderNo() + "/" + bill.dueDate(), head.userNo(), head.orderNo(), bill.dueDate()));
            } catch (RuntimeException e) {
                LOG.warn("账期到期提醒待复核，订单号 {}，异常 {}", head.orderNo(), e.getClass().getSimpleName());
            }
        }
    }

    private void deliver(Channel channel, Notice notice) {
        // 短事务预检后释放锁。崩溃或多实例重入时，外部服务仍以同一订单号及到期日作为防重键。
        var prior = tx.execute(status -> {
            status.setRollbackOnly();
            return receipts.replay(0, ACTION, notice.key(), notice, Delivered.class);
        });
        if (prior != null) return;
        var result = channel.deliver(notice);
        if (result == null || !notice.key().equals(result.key()) || result.receiptNo() == null
                || result.receiptNo().isBlank() || result.receiptNo().length() > 128) {
            LOG.warn("账期提醒未取得有效回执，订单号 {}", notice.orderNo());
            return;
        }
        tx.executeWithoutResult(status -> receipts.run(0, ACTION, notice.key(), notice, Delivered.class, () -> result));
    }
}
