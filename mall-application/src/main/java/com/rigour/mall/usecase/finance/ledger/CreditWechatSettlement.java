package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.credit.api.CreditRepayments;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerPosting;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 微信还款与财务确认共用订单锁、合同和净应收校验。账期放行已在签约时完成。 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class CreditWechatSettlement {
    private final TradeOrderAdministration writes;
    private final TradeOrderReads orders;
    private final FinanceLedgers ledgers;
    private final CreditEvidence evidence;
    private final ReceivableReturns returns;
    private final CreditRepayments repayments;

    CreditWechatSettlement(TradeOrderAdministration writes, TradeOrderReads orders, FinanceLedgers ledgers,
                           CreditEvidence evidence, ReceivableReturns returns, CreditRepayments repayments) {
        this.writes = writes;
        this.orders = orders;
        this.ledgers = ledgers;
        this.evidence = evidence;
        this.returns = returns;
        this.repayments = repayments;
    }

    /** 已校验会员绑定，在登记支付流水的事务内重新核对归属和金额。 */
    public long lockAmount(OrderHead expected) {
        String no = expected.orderNo();
        var order = writes.lockOrder(no) == null ? null : orders.find(no);
        if (order == null || !expected.userNo().equals(order.userNo()) || !no.equals(order.orderNo())) {
            throw TradeError.ORDER_INVISIBLE.exception();
        }
        if (!Objects.equals(order.pricingVersion(), expected.pricingVersion())) {
            throw TradeError.PAYMENT_PRICE_CHANGED.exception();
        }
        var bill = bill(no);
        if (!ledgers.collectionTransactions(List.of(no), true).isEmpty()) {
            throw FinanceError.PAYMENT_TXN_STATE_CONFLICT.exception();
        }
        check(order, bill, List.of());
        return LedgerPolicy.unpaid(bill).movePointRight(2).longValueExact();
    }

    /** 调用方已锁订单并持久化渠道到账证据。仅相同微信收款的重放可直接返回。 */
    public void settle(OrderHead order, String txnNo, String serial) {
        String no = order.orderNo();
        var bill = bill(no);
        var matches = ledgers.collectionTransactions(List.of(no), true);
        if (matches.size() != 1 || !txnNo.equals(matches.getFirst().paymentTxnNo())
                || !serial.equals(matches.getFirst().transactionNo())) {
            throw FinanceError.PAYMENT_TXN_STATE_CONFLICT.exception();
        }
        var payment = matches.getFirst();
        if (bill.status() == LedgerStatus.PAID && serial.equals(bill.receiptTransactionNo())
                && PaymentTransactions.CHANNEL_WECHAT.equals(bill.receiptChannel())
                && (payment.verified() || payment.originalReceipt()) && ledgers.confirmed(bill.accountNo())) {
            return;
        }
        boolean receivableOnly = check(order, bill, matches);
        ledgers.receive(List.of(new LedgerPosting(bill, null, serial, payment.channel(), false,
                payment.amount(), payment.paidAt(), List.of())));
        if (!receivableOnly) repayments.releaseAutomatic(new CreditRepayments.Payment(no, order.clubCode(), bill.accountNo(),
                order.payableAmount(), payment.amount()));
    }

    private LedgerBalance bill(String no) {
        var bill = ledgers.receivableByOrder(no, true);
        if (bill == null || !no.equals(bill.orderNo())) {
            throw FinanceError.COLLECTION_ORDER_MISSING.exception();
        }
        return bill;
    }

    private boolean check(OrderHead order, LedgerBalance bill, List<LedgerTransaction> matches) {
        var error = LedgerPolicy.collectionError(bill, order, matches);
        if (error != null) {
            throw error.exception();
        }
        boolean receivableOnly = evidence.check(order, bill, true);
        if (returns.pending(order.orderNo())) {
            throw FinanceError.COLLECTION_RETURN_PENDING.exception();
        }
        return receivableOnly;
    }
}
