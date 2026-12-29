package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.CreditInbox;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseCreditInbox implements CreditInbox {
    private final CreditRepaymentMapper mapper;
    private final IdGenerator ids;

    DatabaseCreditInbox(CreditRepaymentMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    @Override
    public Map<String, Progress> progress(List<String> orders) {
        return orders.isEmpty() ? Map.of() : mapper.reminderProgress(orders).stream()
                .collect(Collectors.toMap(Progress::orderNo, Function.identity()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void post(String orderNo, String clubCode, String node, LocalDate due, BigDecimal unpaid) {
        if (unpaid.signum() <= 0 || mapper.postReminder(ids.nextId(), orderNo, clubCode, node, due, unpaid) != 1) {
            throw new IllegalStateException("账期站内提醒写入失败");
        }
    }
}
