package com.rigour.mall.usecase.payment;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation;
import com.rigour.mall.usecase.finance.returns.SalesReturns;
import com.rigour.mall.usecase.trade.AdminOrderIdempotency;
import com.rigour.mall.usecase.trade.AdminOrderPermissions;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 后台退款失败重试：仅允许对已明确失败且已核实未出款的当前轮次重试一次，
 * 复用原 TK 与受保护的 SalesReturns 状态机；幂等键重复只返回首次结果。
 * 提交后立即触发一次核对，失败由 30 秒轮询兜底。
 */
@Service
public class RefundRetryCommands {
    private static final Logger LOG = LoggerFactory.getLogger(RefundRetryCommands.class);
    private static final Pattern ORDER_NUMBER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,31}");
    private static final Pattern REFUND_NUMBER = Pattern.compile("TK[1-9][0-9]{0,18}");

    private final TradeOrderReads orders;
    private final OrderReturns returns;
    private final SalesReturns sales;
    private final RefundReconciliation reconciliation;
    private final AdminOrderIdempotency idempotency;
    private final StaffPlatform staff;
    private final TransactionTemplate tx;

    public record RetryResult(String refundNo, int attemptNo, String status) {}

    public RefundRetryCommands(TradeOrderReads orders, OrderReturns returns, SalesReturns sales,
                               RefundReconciliation reconciliation, AdminOrderIdempotency idempotency,
                               StaffPlatform staff, PlatformTransactionManager transactions) {
        this.orders = orders;
        this.returns = returns;
        this.sales = sales;
        this.reconciliation = reconciliation;
        this.idempotency = idempotency;
        this.staff = staff;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** 重试一次已失败退款轮次并返回新轮次；同键重复提交返回首次结果，不重复重试或审计。 */
    public RetryResult retry(Actor actor, String orderNo, String refundNo, String key) {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.REFUND_RETRY);
        if (orderNo == null || !ORDER_NUMBER.matcher(orderNo).matches()) {
            throw TradeError.ORDER_NUMBER_FORMAT_INVALID.exception();
        }
        if (refundNo == null || !REFUND_NUMBER.matcher(refundNo).matches()) {
            throw FinanceError.REFUND_CREDENTIAL_INVALID.exception();
        }
        RetryResult result = tx.execute(status -> {
            if (orders.find(orderNo) == null) {
                throw TradeError.ORDER_NOT_FOUND.exception();
            }
            return idempotency.run(actor.access().id(), "ORDER_REFUND_RETRY", key, List.of(orderNo, refundNo),
                    RetryResult.class, () -> retryAttempt(actor, orderNo, refundNo));
        });
        try {
            reconciliation.reconcileRefund(orderNo, refundNo);
        } catch (RuntimeException failure) {
            LOG.warn("退款重试后立即核对失败，由轮询兜底，订单号={}，退款单号={}，异常={}",
                    orderNo, refundNo, failure.getClass().getSimpleName());
        }
        return result;
    }

    private RetryResult retryAttempt(Actor actor, String orderNo, String refundNo) {
        var entry = returns.entries(orderNo).stream()
                .filter(e -> refundNo.equals(e.refundNo())).findFirst().orElse(null);
        if (entry == null || !("REFUND_CASH".equals(entry.kind()) || "CANCEL_REFUND".equals(entry.kind()))) {
            throw FinanceError.REFUND_RECORD_NOT_FOUND.exception();
        }
        if (entry.attemptNo() == null || entry.notifiedAt() == null
                || !"FAILED".equals(entry.refundStatus()) || !"FAILED".equals(entry.attemptStatus())
                || !FinanceNumber.validExternalSerial(entry.failureCode())
                || entry.paymentNo() == null || entry.amount() == null || entry.amount().signum() <= 0) {
            throw FinanceError.REFUND_RETRY_FORBIDDEN.exception();
        }
        var attempt = new SalesReturns.Attempt(orderNo, refundNo, entry.paymentNo(), entry.amount(), entry.attemptNo());
        var next = sales.retry(attempt);
        staff.record(actor, "订单退款", "REFUND_RETRY", refundNo, true);
        return new RetryResult(next.refundNo(), next.attemptNo(), next.status());
    }
}
