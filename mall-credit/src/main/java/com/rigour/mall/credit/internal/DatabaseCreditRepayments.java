package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.CreditError;
import com.rigour.mall.credit.api.CreditRepayments;
import com.rigour.mall.credit.internal.CreditRepaymentMapper.Movement;
import com.rigour.mall.credit.internal.CreditRepaymentMapper.Reservation;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PrefixedId;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 按原订单占用释放，保留冻结额、账户状态以及其他订单占用。 */
@Service
class DatabaseCreditRepayments implements CreditRepayments {
    private static final PrefixedId ORDER = new PrefixedId("DD");
    private static final PrefixedId RECEIVABLE = new PrefixedId("AR");
    private final CreditRepaymentMapper mapper;
    private final IdGenerator ids;

    DatabaseCreditRepayments(CreditRepaymentMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int release(List<Payment> payments, long actor) {
        return releaseBatch(payments, actor);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseAutomatic(Payment payment) {
        releaseBatch(List.of(payment), null);
    }

    private int releaseBatch(List<Payment> payments, Long actor) {
        if (payments == null) throw mismatch();
        if (payments.isEmpty()) return 0;
        var orders = new HashMap<String, Payment>();
        var receivables = new HashSet<String>();
        for (var payment : payments) {
            // 还款引用原账款编号，不能把历史编号改写成新单格式。REPAY 按应收编号防重。
            if (payment == null || payment.orderNo() == null || payment.orderNo().isBlank()
                    || payment.receivableNo() == null || payment.receivableNo().isBlank()
                    || payment.payable() == null || payment.received() == null
                    || !receivables.add(payment.receivableNo())
                    || orders.putIfAbsent(payment.orderNo(), payment) != null) throw mismatch();
        }
        var rows = mapper.reservations(orders.keySet().stream().sorted().toList());
        var missing = new ArrayList<>(orders.keySet());
        missing.removeAll(rows.stream().map(Reservation::orderNo).collect(Collectors.toSet()));
        if (!missing.isEmpty() && mapper.hasReservationHistory(missing)) throw mismatch();
        if (rows.isEmpty()) return 0;

        // 以核销单的俱乐部编码批量锁定账户，原预占的账户主键仅用于防止历史串账。
        var clubs = rows.stream().map(row -> {
            var payment = orders.get(row.orderNo());
            if (payment == null) throw mismatch();
            return payment.clubCode();
        }).toList();
        if (clubs.stream().anyMatch(code -> code == null || code.isBlank())) throw mismatch();
        var accounts = mapper.accounts(clubs.stream().distinct().sorted().toList()).stream()
                .collect(Collectors.toMap(CreditRepaymentMapper.Account::clubCode, Function.identity()));
        var balances = new TreeMap<String, BigDecimal>();
        var changes = new ArrayList<Movement>();
        for (var row : rows) {
            var payment = orders.get(row.orderNo());
            var account = accounts.get(payment.clubCode());
            if (account == null || row.accountId() != account.id()
                    || row.clubCode() != null && !row.clubCode().equals(account.clubCode())
                    || row.reserved().compareTo(payment.payable()) != 0 || row.released().signum() < 0) throw mismatch();
            var remainder = row.reserved().subtract(row.released());
            if ("RELEASED".equals(row.status()) && remainder.signum() == 0) continue;
            String expectedStatus = row.released().signum() == 0 ? "RESERVED" : "PARTIAL_RELEASED";
            if (!expectedStatus.equals(row.status()) || payment.received().signum() <= 0
                    || payment.received().compareTo(remainder) > 0) throw mismatch();
            // 若之前有内部调减，仅归还剩余占额。按订单号顺序计算同账户每笔还款后的余额。
            var after = balances.getOrDefault(account.clubCode(), account.used()).subtract(remainder);
            if (after.signum() < 0) throw mismatch();
            balances.put(account.clubCode(), after);
            // 只有实际新增 REPAY 流水时检查来源号，不改写历史 AR，也不将其与订单主键比较。
            if (ORDER.parse(row.orderNo()).isEmpty() || RECEIVABLE.parse(payment.receivableNo()).isEmpty()) {
                throw mismatch();
            }
            changes.add(new Movement(ids.nextId(), account.id(), account.clubCode(), row.orderNo(), payment.receivableNo(), remainder.negate(), after));
        }
        var accountsToUpdate = balances.entrySet().stream()
                .map(e -> new CreditRepaymentMapper.Balance(e.getKey(), e.getValue())).toList();
        if (!changes.isEmpty() && (mapper.releaseAccounts(accountsToUpdate, actor) != balances.size()
                || mapper.closeReservations(changes, actor) != changes.size()
                || mapper.append(changes, actor) != changes.size())) throw mismatch();
        return changes.size();
    }

    private static BizException mismatch() {
        return CreditError.REPAYMENT_MISMATCH.exception();
    }
}
