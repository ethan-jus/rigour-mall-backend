package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.CreditError;
import com.rigour.mall.credit.api.ReturnCredits;
import com.rigour.mall.credit.internal.ReturnCreditMapper.Movement;
import com.rigour.mall.credit.internal.ReturnCreditMapper.Reservation;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PrefixedId;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 只退回已核实的未还占用，已结清的金额由退款流程处理。 */
@Service
class DatabaseReturnCredits implements ReturnCredits {
    private static final PrefixedId ORDER = new PrefixedId("DD");
    private static final PrefixedId AFTER_SALE = new PrefixedId("SH");
    private final ReturnCreditMapper mapper;
    private final CreditRepaymentMapper repayment;
    private final IdGenerator ids;

    DatabaseReturnCredits(ReturnCreditMapper mapper, CreditRepaymentMapper repayment, IdGenerator ids) {
        this.mapper = mapper;
        this.repayment = repayment;
        this.ids = ids;
    }

    @Override
    public Hold find(String orderNo, boolean lock) {
        if (lock && !TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("锁定退货授信额度前需要业务事务");
        }
        var row = reservation(orderNo, lock);
        return row == null ? null : new Hold(row.clubCode(), row.reserved(), row.released());
    }

    private Reservation reservation(String orderNo, boolean lock) {
        if (orderNo == null || orderNo.isBlank()) {
            throw mismatch();
        }
        var row = mapper.find(orderNo, lock);
        if (row == null) {
            if (repayment.hasReservationHistory(List.of(orderNo))) {
                throw mismatch();
            }
            return null;
        }
        if (!orderNo.equals(row.orderNo()) || row.clubCode() == null || row.clubCode().isBlank()
                || row.reserved().signum() <= 0 || row.released().signum() < 0 || row.used() == null) {
            throw mismatch();
        }
        var remaining = row.reserved().subtract(row.released());
        String expected = remaining.signum() == 0 ? "RELEASED"
                : row.released().signum() == 0 ? "RESERVED" : "PARTIAL_RELEASED";
        if (!expected.equals(row.status()) || remaining.signum() < 0 || row.used().compareTo(remaining) < 0) {
            throw mismatch();
        }
        return row;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void verifyRelease(String orderNo, String afterSaleNo, BigDecimal amount) {
        var row = reservation(orderNo, true);
        if (row == null || amount == null || amount.signum() <= 0 || row.released().compareTo(amount) < 0) {
            throw mismatch();
        }
        verifyMovement(mapper.previous(afterSaleNo), row, afterSaleNo, amount);
    }

    private static void verifyMovement(Movement previous, Reservation row, String afterSaleNo, BigDecimal amount) {
        if (previous == null || previous.accountId() != row.accountId() || !row.orderNo().equals(previous.orderNo())
                || previous.clubCode() != null && !previous.clubCode().equals(row.clubCode())
                || !afterSaleNo.equals(previous.afterSaleNo()) || previous.delta().compareTo(amount.negate()) != 0) {
            throw mismatch();
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(String orderNo, String afterSaleNo, BigDecimal amount) {
        if (ORDER.parse(orderNo).isEmpty() || AFTER_SALE.parse(afterSaleNo).isEmpty()
                || amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw CreditError.CREDIT_RETURN_INVALID.exception();
        }
        var row = reservation(orderNo, true);
        if (row == null) {
            throw mismatch();
        }
        // 同一订单串行处理。核验防重键时允许原单已经还清。
        var previous = mapper.previous(afterSaleNo);
        if (previous != null) {
            verifyMovement(previous, row, afterSaleNo, amount);
            return;
        }
        var movement = new Movement(row.accountId(), row.clubCode(), orderNo, afterSaleNo, amount.negate());
        try {
            if (row.reserved().subtract(row.released()).compareTo(amount) < 0
                    || mapper.adjust(row, amount) != 1 || mapper.reduce(row, amount) != 1
                    || mapper.append(ids.nextId(), movement, row.used().subtract(amount)) != 1) {
                throw mismatch();
            }
        } catch (DuplicateKeyException duplicate) {
            throw mismatch();
        }
    }

    private static BizException mismatch() {
        return CreditError.CREDIT_RETURN_MISMATCH.exception();
    }
}
