package com.rigour.mall.usecase.trade;

import com.rigour.mall.credit.api.CreditInbox;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.finance.api.OrderFinanceReads;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CreditEvidence;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 站内提醒以本人可查询的记录为准，不发短信或外部推送。 */
@Component
public class CreditReminderDelivery {
    private static final Logger LOG = LoggerFactory.getLogger(CreditReminderDelivery.class);
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private final MiniContractMapper candidates;
    private final CreditInbox inbox;
    private final CreditReminderCalendar calendar;
    private final PaymentTerms terms;
    private final FinanceLedgers ledgers;
    private final TradeOrderAdministration commands;
    private final TradeOrderReads orders;
    private final CreditEvidence contracts;
    private final OrderFinanceReads finance;
    private final TransactionTemplate tx;
    private Long before;

    CreditReminderDelivery(MiniContractMapper candidates, CreditInbox inbox, CreditReminderCalendar calendar,
            PaymentTerms terms,
            FinanceLedgers ledgers, TradeOrderAdministration commands, TradeOrderReads orders,
            CreditEvidence contracts, OrderFinanceReads finance, PlatformTransactionManager transactions) {
        this.candidates = candidates;
        this.inbox = inbox;
        this.calendar = calendar;
        this.terms = terms;
        this.ledgers = ledgers;
        this.commands = commands;
        this.orders = orders;
        this.contracts = contracts;
        this.finance = finance;
        this.tx = new TransactionTemplate(transactions);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    static LocalDate firstDate(OrderHead order, LocalDate due, int days) {
        var created = order.createdAt().atOffset(ZoneOffset.UTC).atZoneSameInstant(BEIJING).toLocalDate();
        var first = due.minusDays(days);
        return first.isBefore(created) ? created : first;
    }

    /** 本单到期日固定。只按当前配置命中当天节点，不补发，不从上一次发送日顺延。 */
    static String node(LocalDate today, LocalDate due, int days, CreditInbox.Progress prior) {
        if (days <= 0) return null;
        if (today.isBefore(due)) {
            if (!today.equals(due.minusDays(days)) || prior != null && prior.early()) return null;
            return "BEFORE_" + days + "D";
        }
        if (today.equals(due)) return prior != null && prior.dueDay() ? null : "DUE_DAY";
        long overdue = ChronoUnit.DAYS.between(due, today);
        if (overdue % days != 0) return null;
        if (prior != null && prior.lastOverdue() != null && !today.isAfter(prior.lastOverdue())) return null;
        return "OVERDUE_" + overdue + "D";
    }

    @Scheduled(initialDelay = 120000, fixedDelay = 30000)
    public synchronized void scan() {
        var today = calendar.today();
        int days = terms.checkoutPolicy(false).remindDays();
        if (days <= 0) {
            before = null;
            return;
        }
        var page = candidates.reminderCandidates(today, days, before, 100);
        before = page.size() < 100 ? null : page.getLast().id();
        for (var row : page) {
            try {
                tx.executeWithoutResult(status -> deliver(row));
            } catch (RuntimeException e) {
                LOG.warn("账期站内提醒待重试，订单号 {}，异常 {}", row.orderNo(), e.getClass().getSimpleName());
            }
        }
    }

    /** 与收款、退货同序锁单和应收。等锁后重读最新余额、配置和提醒进度，多实例不能重复写入。 */
    private void deliver(MiniContractMapper.Candidate candidate) {
        String no = candidate.orderNo();
        if (commands.lockOrder(no) == null) return;
        var head = orders.find(no);
        if (head == null || !no.equals(head.orderNo()) || head.settlementMode() != OrderSettlementMode.CREDIT
                || head.paymentStage() != OrderPaymentStage.RELEASED || head.closedAt() != null
                || head.workflowStatus() == OrderWorkflowStatus.CLOSED || head.workflowStatus() == OrderWorkflowStatus.CANCELLED
                || head.workflowStatus() == OrderWorkflowStatus.PENDING_SIGN || head.workflowStatus() == OrderWorkflowStatus.PENDING_PAY
                || head.userNo() == null || head.userNo().isBlank() || head.createdAt() == null) return;
        var locked = ledgers.receivableByOrder(no, true);
        if (locked == null || locked.id() != candidate.id() || !no.equals(locked.orderNo())) return;
        var scope = Map.of(head.id(), no);
        var bills = finance.receivablesOnPage(scope);
        if (bills.size() != 1) return;
        var bill = bills.getFirst();
        if (!Objects.equals(bill.receivableNo(), locked.accountNo()) || bill.dueDate() == null
                || !"OPEN".equals(bill.status()) || locked.confirmedAt() != null || !locked.paymentConsistent()
                || bill.settledAt() != null || OrderPaymentMatch.paymentStatus(head.settlementMode(), head.paymentStage(),
                        head.paidAt(), false, bill, head.payableAmount()) != OrderPaymentStatus.UNPAID) return;
        var unpaid = MiniMemberOrders.outstandingAmount(bill);
        if (unpaid == null || unpaid.signum() <= 0) return;
        var signed = contracts.load(List.of(head), true);
        var warnings = OrderPaymentWarnings.onPage(finance, ledgers, scope);
        if (warnings.confirmed().containsKey(no) || warnings.payments().containsKey(no)
                || warnings.describe(head, "UNPAID", bill, signed) != null) return;
        int days = terms.checkoutPolicy(true).remindDays();
        var prior = inbox.progress(List.of(no)).get(no);
        var today = calendar.today();
        if (today.isBefore(firstDate(head, bill.dueDate(), days))) return;
        var node = node(today, bill.dueDate(), days, prior);
        if (node != null) inbox.post(no, head.clubCode(), node, bill.dueDate(), unpaid);
    }
}
