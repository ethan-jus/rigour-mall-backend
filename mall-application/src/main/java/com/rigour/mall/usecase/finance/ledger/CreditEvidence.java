package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.contract.api.OrderAgreementFact;
import com.rigour.mall.contract.api.OrderContractReads;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 核对订单、账款和签约时冻结的事实。历史记录缺失时保留原单，暂停资金操作。 */
@Component
public class CreditEvidence {
    private final OrderContractReads contracts;

    CreditEvidence(OrderContractReads contracts) {
        this.contracts = contracts;
    }

    /** 批量按原订单号核对签约，写入操作使用锁定读。 */
    public Map<Long, OrderAgreementFact> load(Collection<OrderHead> heads, boolean lock) {
        var scope = heads.stream().filter(CreditEvidence::releasedCredit)
                .collect(Collectors.toMap(OrderHead::id, OrderHead::orderNo));
        if (scope.isEmpty()) return Map.of();
        var facts = lock ? contracts.lockAgreements(scope) : contracts.agreementsOnPage(scope);
        return facts.stream().collect(Collectors.toMap(OrderAgreementFact::orderId, Function.identity(), (a, b) -> {
            throw FinanceError.CREDIT_MULTIPLE_CONTRACTS.exception();
        }));
    }

    /** 提醒、列表和汇总均以订单对应的原始账款为准。退货调减不改变原始应收。 */
    public static boolean matchesBill(OrderHead order, String clubCode, BigDecimal original, BigDecimal net) {
        return order.clubCode() != null && order.clubCode().equals(clubCode)
                && LedgerPolicy.matchesAmount(order, original, net);
    }

    static boolean releasedCredit(OrderHead order) {
        return order != null && order.settlementMode() == OrderSettlementMode.CREDIT
                && order.paymentStage() == OrderPaymentStage.RELEASED
                && order.workflowStatus() != OrderWorkflowStatus.PENDING_SIGN
                && order.workflowStatus() != OrderWorkflowStatus.PENDING_PAY;
    }

    /** 列表与提交共用校验。按北京时间下单日核算，不使用当前合同模板或退款后的余额。 */
    public static String warning(OrderHead order, LocalDate due, Map<Long, OrderAgreementFact> signed) {
        var error = contractError(order, due, signed);
        return error == null ? null : error.detail();
    }

    public static FinanceError contractError(OrderHead order, LocalDate due, Map<Long, OrderAgreementFact> signed) {
        if (!releasedCredit(order)) return null;
        var fact = signed.get(order.id());
        if (fact == null || !"SIGNED".equals(fact.status()) || fact.signedAt() == null) {
            return FinanceError.CREDIT_CONTRACT_MISSING;
        }
        if (order.clubCode() == null || !order.clubCode().equals(fact.clubCode())
                || order.userNo() == null || !order.userNo().equals(fact.signer())
                || fact.amount() == null || fact.amount().compareTo(order.payableAmount()) != 0
                || order.creditDays() == null || order.creditDays() <= 0 || !order.creditDays().equals(fact.creditDays())
                || due == null || !due.equals(fact.dueDate()) || order.createdAt() == null
                || !due.equals(order.createdAt().atOffset(ZoneOffset.UTC).atZoneSameInstant(ZoneId.of("Asia/Shanghai"))
                        .toLocalDate().plusDays(order.creditDays()))) {
            return FinanceError.CREDIT_CONTRACT_MISMATCH;
        }
        return null;
    }

    /** 仅账期单需核对已签合同，现金单继续走支付凭据校验。返回是否为明确按应收结算的新账期单。 */
    public boolean check(OrderHead order, LedgerBalance balance, boolean lock) {
        if (order.settlementMode() != OrderSettlementMode.CREDIT) return false;
        if (!releasedCredit(order) || !matchesBill(order, balance.clubCode(), balance.originalAmount(), balance.amount())) {
            throw FinanceError.CREDIT_RELEASE_MISMATCH.exception();
        }
        var facts = load(List.of(order), lock);
        var reason = contractError(order, balance.dueDate(), facts);
        if (reason != null) throw reason.exception();
        return facts.get(order.id()).receivableOnly();
    }
}
