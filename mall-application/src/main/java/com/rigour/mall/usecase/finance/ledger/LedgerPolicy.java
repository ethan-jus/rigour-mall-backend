package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** 页面按钮与写接口共用同一套账款权限和结清条件。 */
final class LedgerPolicy {
    private LedgerPolicy() {}

    static boolean granted(Actor actor, String code) {
        return actor.access().permissions().get(code) == Scope.ALL;
    }

    static void require(Actor actor, String menu, String action) {
        if (!granted(actor, menu) || (action != null && !granted(actor, menu + "." + action))) {
            throw BizException.forbidden("缺少对应的财务账款权限");
        }
    }

    static LedgerBalance existing(LedgerBalance balance) {
        if (balance == null) {
            throw BizException.notFound("账款不存在或已失效");
        }
        return balance;
    }

    static BigDecimal unpaid(LedgerBalance row) {
        return row.amount().subtract(row.paidAmount());
    }

    static boolean open(LedgerBalance row) {
        return (row.status() == LedgerStatus.OPEN || row.status() == LedgerStatus.PARTIAL_PAID)
                && row.paidAmount().signum() >= 0 && unpaid(row).signum() > 0;
    }

    static boolean supplementable(LedgerBalance row) {
        return row.status() == LedgerStatus.PAID && row.lastPaymentNo() != null
                && row.paidAmount().signum() > 0 && unpaid(row).signum() == 0;
    }

    /** 现金必须有唯一、已核验的渠道付款。账期允许财务登记已核实的银行流水，但不得代替签约放行。 */
    static boolean collectible(LedgerBalance balance, OrderHead order, List<LedgerTransaction> payments) {
        if (!open(balance) || order == null || order.workflowStatus() == OrderWorkflowStatus.CANCELLED
                || order.workflowStatus() == OrderWorkflowStatus.CLOSED
                || !Objects.equals(order.clubCode(), balance.clubCode())
                || balance.amount().compareTo(order.payableAmount()) > 0 || payments.size() > 1) {
            return false;
        }
        boolean credit = order.settlementMode() == OrderSettlementMode.CREDIT;
        if (credit && (order.paymentStage() != OrderPaymentStage.RELEASED || order.clubCode() == null)) {
            return false;
        }
        if (payments.isEmpty()) {
            return credit;
        }
        LedgerTransaction payment = payments.getFirst();
        return payment.amount().compareTo(unpaid(balance)) == 0
                && (payment.pricingVersion() == null || payment.pricingVersion().equals(order.pricingVersion()));
    }
}
