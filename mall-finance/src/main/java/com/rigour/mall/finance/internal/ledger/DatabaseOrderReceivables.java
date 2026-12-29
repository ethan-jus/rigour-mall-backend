package com.rigour.mall.finance.internal.ledger;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.ledger.OrderReceivables;
import com.rigour.mall.finance.internal.FinanceAmounts;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 应收与交易单同事务。业务流水或分批明细出现后不允许销售改写金额。 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
class DatabaseOrderReceivables implements OrderReceivables {
    private final OrderReceivableMapper mapper;
    private final IdGenerator ids;

    DatabaseOrderReceivables(OrderReceivableMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    @Override
    public String open(String orderNo, String clubCode, BigDecimal amount, LocalDate dueDate) {
        FinanceAmounts.requirePositive(amount);
        if (!FinanceNumber.validOrder(orderNo) || dueDate != null && (clubCode == null || clubCode.isBlank())) {
            throw FinanceError.RECEIVABLE_OWNER_INVALID.exception();
        }
        long id = ids.nextId();
        String no = FinanceNumber.RECEIVABLE.generate(id);
        if (mapper.open(id, no, orderNo, clubCode, amount, dueDate) != 1) {
            throw FinanceError.RECEIVABLE_CREATION_FAILED.exception();
        }
        return no;
    }

    @Override
    public void reprice(String orderNo, String clubCode, BigDecimal previous, BigDecimal amount, long actorId) {
        FinanceAmounts.requirePositive(amount);
        change(orderNo, clubCode, previous, amount, actorId);
    }

    @Override
    public void close(String orderNo, String clubCode, BigDecimal previous, Long actorId) {
        change(orderNo, clubCode, previous, null, actorId);
    }

    private void change(String orderNo, String clubCode, BigDecimal previous, BigDecimal amount, Long actorId) {
        Long version = mapper.lockVersion(orderNo);
        if (version == null) {
            // 新俱乐部现金单必须同步改应收，保留历史个人单和关闭流程原有的容错。
            if (amount != null && clubCode != null) throw FinanceError.RECEIVABLE_CHANGED.exception();
            return;
        }
        if (mapper.change(orderNo, clubCode, previous, amount, version, actorId) != 1) {
            throw FinanceError.RECEIVABLE_CHANGED.exception();
        }
    }
}
