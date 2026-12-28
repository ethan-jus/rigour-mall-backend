package com.rigour.mall.finance.internal;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.foundation.PrefixedId;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 支付流水读写与条件状态转换；写入由调用方先锁定订单，状态以数据库条件更新收敛。 */
@Service
class DatabasePaymentTransactions implements PaymentTransactions {
    private static final PrefixedId TXN_NO = new PrefixedId("ZF");
    private final PaymentTransactionMapper mapper;

    DatabasePaymentTransactions(PaymentTransactionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public LocalDateTime repaymentExpiry(String txnNo) {
        return mapper.repaymentExpiry(txnNo);
    }

    @Override
    public List<Txn> expiredRepayments(long afterId, int limit) {
        return mapper.expiredRepayments(afterId, limit);
    }

    @Override
    public List<Txn> all(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            throw FinanceError.CASH_ORDER_INVALID.exception();
        }
        return mapper.all(orderNo);
    }

    @Override
    public Txn find(String txnNo) {
        if (txnNo == null || TXN_NO.parse(txnNo).isEmpty()) {
            return null;
        }
        return mapper.find(txnNo);
    }

    @Override
    public Txn lock(String orderNo, String txnNo) {
        return mapper.lock(orderNo, txnNo);
    }

    @Override
    public Txn findOccupant(String channel, String channelTxnNo) {
        if (channel == null || channel.isBlank() || channelTxnNo == null || channelTxnNo.isBlank()) {
            return null;
        }
        return mapper.findOccupant(channel, channelTxnNo);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int insert(NewTxn txn) {
        if (txn == null || txn.id() <= 0 || !TXN_NO.matches(txn.txnNo(), txn.id())
                || txn.orderNo() == null || txn.orderNo().isBlank()
                || !CHANNEL_WECHAT.equals(txn.channel()) || !CURRENCY_CNY.equals(txn.currency())
                || txn.priceVersion() < 1) {
            throw FinanceError.PAYMENT_TXN_STATE_CONFLICT.exception();
        }
        if (txn.amount() == null || txn.amount().signum() <= 0 || txn.amount().stripTrailingZeros().scale() > 2) {
            throw FinanceError.AMOUNT_INVALID.exception();
        }
        return mapper.insert(txn);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int claim(long id, String orderNo, String txnNo, String channelTxnNo, LocalDateTime paidAt) {
        if (id <= 0 || orderNo == null || txnNo == null || channelTxnNo == null || channelTxnNo.isBlank()
                || paidAt == null) {
            throw FinanceError.CASH_REFERENCE_REQUIRED.exception();
        }
        return mapper.claim(id, orderNo, txnNo, channelTxnNo, paidAt);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int close(String orderNo, String txnNo) {
        return mapper.close(orderNo, txnNo);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int fail(String orderNo, String txnNo) {
        return mapper.fail(orderNo, txnNo);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int markReconcile(String orderNo, String txnNo) {
        return mapper.markReconcile(orderNo, txnNo);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int reconcileSucceeded(String orderNo, String txnNo) {
        return mapper.reconcileSucceeded(orderNo, txnNo);
    }
}
