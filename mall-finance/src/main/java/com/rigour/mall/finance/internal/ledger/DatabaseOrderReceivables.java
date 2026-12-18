package com.rigour.mall.finance.internal.ledger;

import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.ledger.OrderReceivables;
import com.rigour.mall.finance.internal.FinanceAmounts;
import com.rigour.mall.foundation.BizException;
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
        if (orderNo == null || orderNo.isBlank() || dueDate != null && (clubCode == null || clubCode.isBlank())) {
            throw BizException.stateConflict("应收关联订单或账期主体无效");
        }
        long id = ids.nextId();
        String no = FinanceNumber.RECEIVABLE.generate(id);
        if (mapper.open(id, no, orderNo, clubCode, amount, dueDate) != 1) {
            throw BizException.stateConflict("无法生成订单应收");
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
        if (version == null) return;
        if (mapper.change(orderNo, clubCode, previous, amount, version, actorId) != 1) {
            throw BizException.stateConflict("应收已发生变化，不能调整或删除订单");
        }
    }
}
