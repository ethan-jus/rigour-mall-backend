package com.rigour.mall.usecase.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Access;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation;
import com.rigour.mall.usecase.finance.returns.SalesReturns;
import com.rigour.mall.usecase.trade.AdminOrderIdempotency;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

class RefundRetryCommandsTest {
    private static final Actor ALLOWED = actor(Map.of("orders", Scope.ALL, "orders.refundRetry", Scope.ALL));
    private final TradeOrderReads orders = mock(TradeOrderReads.class);
    private final OrderReturns returns = mock(OrderReturns.class);
    private final SalesReturns sales = mock(SalesReturns.class);
    private final RefundReconciliation reconciliation = mock(RefundReconciliation.class);
    private final AdminOrderIdempotency idempotency = mock(AdminOrderIdempotency.class);
    private final StaffPlatform staff = mock(StaffPlatform.class);
    private final RefundRetryCommands commands = new RefundRetryCommands(orders, returns, sales, reconciliation,
            idempotency, staff, noopTx());

    @BeforeEach
    void setUp() {
        when(idempotency.run(anyLong(), anyString(), anyString(), any(), eq(RefundRetryCommands.RetryResult.class), any()))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(5)).get());
    }

    @Test
    void retryStartsNextAttemptRecordsAuditAndTriggersReconcile() {
        when(orders.find("DD1")).thenReturn(order());
        when(returns.entries("DD1")).thenReturn(List.of(failedEntry()));
        when(sales.retry(new SalesReturns.Attempt("DD1", "TK1", "ZF1", new BigDecimal("50.00"), 1)))
                .thenReturn(new SalesReturns.Instruction("DD1", "SH1", "TK1", "ZF1", new BigDecimal("50.00"),
                        "PENDING", 2));

        var result = commands.retry(ALLOWED, "DD1", "TK1", "key-1");

        assertThat(result).isEqualTo(new RefundRetryCommands.RetryResult("TK1", 2, "PENDING"));
        verify(staff).record(ALLOWED, "订单退款", "REFUND_RETRY", "TK1", true);
        verify(reconciliation).reconcileRefund("DD1", "TK1");
    }

    @Test
    void reconcileFailureAfterRetryIsSwallowedForPollingFallback() {
        when(orders.find("DD1")).thenReturn(order());
        when(returns.entries("DD1")).thenReturn(List.of(failedEntry()));
        when(sales.retry(any())).thenReturn(new SalesReturns.Instruction("DD1", "SH1", "TK1", "ZF1",
                new BigDecimal("50.00"), "PENDING", 2));
        org.mockito.Mockito.doThrow(new IllegalStateException("channel down"))
                .when(reconciliation).reconcileRefund("DD1", "TK1");

        var result = commands.retry(ALLOWED, "DD1", "TK1", "key-1");

        assertThat(result.attemptNo()).isEqualTo(2);
    }

    @Test
    void requiresGlobalOrdersAndRefundRetryPermissions() {
        var noOrders = actor(Map.of("orders.refundRetry", Scope.ALL));
        var noRetry = actor(Map.of("orders", Scope.ALL));
        var unitScope = actor(Map.of("orders", Scope.ALL, "orders.refundRetry", Scope.UNIT));

        for (var denied : List.of(noOrders, noRetry, unitScope)) {
            assertPermissionDenied(() -> commands.retry(denied, "DD1", "TK1", "key-1"));
        }
        verifyNoInteractions(orders, returns, sales, reconciliation, idempotency, staff);
    }

    @Test
    void validatesOrderAndRefundNumbersAndExistence() {
        assertTradeError(() -> commands.retry(ALLOWED, "bad no", "TK1", "key-1"),
                TradeError.ORDER_NUMBER_FORMAT_INVALID);
        assertFinanceError(() -> commands.retry(ALLOWED, "DD1", "BAD", "key-1"),
                FinanceError.REFUND_CREDENTIAL_INVALID);

        when(orders.find("DD1")).thenReturn(null);
        assertTradeError(() -> commands.retry(ALLOWED, "DD1", "TK1", "key-1"), TradeError.ORDER_NOT_FOUND);
        verifyNoInteractions(sales, reconciliation, staff);
    }

    @Test
    void rejectsMissingRecordWrongTypeOrUnverifiedFailure() {
        when(orders.find("DD1")).thenReturn(order());
        when(returns.entries("DD1")).thenReturn(List.of());

        assertFinanceError(() -> commands.retry(ALLOWED, "DD1", "TK1", "key-1"),
                FinanceError.REFUND_RECORD_NOT_FOUND);
        verifyNoInteractions(sales, reconciliation, staff);

        when(returns.entries("DD1")).thenReturn(List.of(failedEntry()));
        var notNotified = new OrderReturns.Entry(21L, "DD1", "SH1", "YS1", "REFUND_CASH", new BigDecimal("50.00"),
                "PENDING", "TK1", "ZF1", null, "FAILED", new BigDecimal("50.00"), null, 1, "FAILED", null,
                "WX_REFUND_CLOSED");
        when(returns.entries("DD1")).thenReturn(List.of(notNotified));
        assertFinanceError(() -> commands.retry(ALLOWED, "DD1", "TK1", "key-1"),
                FinanceError.REFUND_RETRY_FORBIDDEN);

        var succeeded = new OrderReturns.Entry(21L, "DD1", "SH1", "YS1", "REFUND_CASH", new BigDecimal("50.00"),
                "PENDING", "TK1", "ZF1", null, "SUCCEEDED", new BigDecimal("50.00"),
                LocalDateTime.of(2026, 12, 22, 3, 1), 1, "SUCCEEDED", LocalDateTime.of(2026, 12, 22, 3, 1), null);
        when(returns.entries("DD1")).thenReturn(List.of(succeeded));
        assertFinanceError(() -> commands.retry(ALLOWED, "DD1", "TK1", "key-1"),
                FinanceError.REFUND_RETRY_FORBIDDEN);
        verify(sales, never()).retry(any());
        verifyNoInteractions(reconciliation, staff);
    }

    private static OrderReturns.Entry failedEntry() {
        return new OrderReturns.Entry(21L, "DD1", "SH1", "YS1", "REFUND_CASH", new BigDecimal("50.00"), "PENDING",
                "TK1", "ZF1", null, "FAILED", new BigDecimal("50.00"), null, 1, "FAILED",
                LocalDateTime.of(2026, 12, 22, 3, 0), "WX_REFUND_CLOSED");
    }

    private static Actor actor(Map<String, Scope> permissions) {
        return new Actor(new Access(7L, "staff", "员工", 1, false, List.of(), Set.of(), Set.of(), permissions),
                "127.0.0.1");
    }

    private static OrderHead order() {
        BigDecimal amount = new BigDecimal("123.45");
        LocalDateTime created = LocalDateTime.of(2026, 12, 22, 1, 0);
        return new OrderHead(1L, "DD1", "UY1001", null, "PERSONAL", OrderSettlementMode.CASH,
                OrderWorkflowStatus.TO_SHIP, null, null, amount, BigDecimal.ZERO, amount, BigDecimal.ONE,
                "SYSTEM_QUOTE", 1L, created, null, null, null, created.plusMinutes(90), null, null, null,
                BigDecimal.ZERO, null, null, null, null, 1);
    }

    private static void assertPermissionDenied(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason())
                        .isEqualTo(TradeError.ADMIN_ORDER_PERMISSION_REQUIRED));
    }

    private static void assertTradeError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                         TradeError expected) {
        assertThatThrownBy(call).isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason()).isEqualTo(expected));
    }

    private static void assertFinanceError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                           FinanceError expected) {
        assertThatThrownBy(call).isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).reason()).isEqualTo(expected));
    }

    private static PlatformTransactionManager noopTx() {
        return new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {}

            @Override
            protected void doCommit(DefaultTransactionStatus status) {}

            @Override
            protected void doRollback(DefaultTransactionStatus status) {}
        };
    }
}
