package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderSubmissionAddress;
import com.rigour.mall.trade.api.OrderSubmissionDraft;
import com.rigour.mall.trade.api.OrderSubmissionGift;
import com.rigour.mall.trade.api.OrderSubmissionItem;
import com.rigour.mall.trade.api.OrderSubmissionReceipt;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.SalesOrderNumber;
import com.rigour.mall.trade.api.TradeCheckoutOrders;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.TradeProductDisableGuard;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** 只经交易接口构造样本。跨模块的签约凭据由测试替身确认，无需真实签署或付款。 */
@Testcontainers
@ActiveProfiles("local")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "mall.trade.fulfillment.cron=-", "mall.trade.cash.expiry.cron=-"})
class TradeProductDisableGuardTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");
    @Container static final GenericContainer<?> redis = new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        String password = UUID.randomUUID().toString();
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("mall.dev.username", () -> "qa-trade-guard");
        properties.add("mall.dev.password", () -> password);
    }

    @Autowired TradeProductDisableGuard guard;
    @Autowired TradeCheckoutOrders checkout;
    @Autowired TradeOrderReads reads;
    @Autowired TradeOrderAdministration operations;
    @Autowired IdGenerator ids;
    @Autowired PlatformTransactionManager manager;
    @MockitoBean TradeCheckoutOrders.SignedCreditVerification verification;

    @Test
    void requiresValidProductAndFreshWriteTransaction() {
        assertThatThrownBy(() -> guard.hasPendingCashOrder(null)).isInstanceOf(BizException.class);
        for (String invalid : List.of("", " ", " SP", "SP ", "X".repeat(65))) {
            assertThatThrownBy(() -> guard.hasPendingCashOrder(invalid)).isInstanceOf(BizException.class);
        }
        assertThatThrownBy(() -> guard.requireNoPendingCashOrder("SP")).isInstanceOf(IllegalTransactionStateException.class);
        var snapshot = transaction();
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThatThrownBy(() -> snapshot.executeWithoutResult(s -> guard.requireNoPendingCashOrder("SP")))
                .isInstanceOf(IllegalStateException.class);
        var readOnly = transaction();
        readOnly.setReadOnly(true);
        assertThatThrownBy(() -> readOnly.executeWithoutResult(s -> guard.requireNoPendingCashOrder("SP")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void checksAllRealPurchasesAcrossSkusAndIgnoresGiftAndRemovedOrder() {
        var first = create("SP-GUARD", false);
        var second = create("SP-GUARD", false);
        assertThat(guard.hasPendingCashOrder("SP-GUARD")).isTrue();
        assertThat(guard.hasPendingCashOrder("SP-GUARD-GIFT")).isFalse();
        assertThat(guard.hasPendingCashOrder("SP-GUAR")).isFalse();
        transaction().executeWithoutResult(s -> operations.delete(first.orderId(), first.version(), 1L));
        assertThatThrownBy(() -> transaction().executeWithoutResult(s -> guard.requireNoPendingCashOrder("SP-GUARD")))
                .isInstanceOf(BizException.class).hasMessageContaining("待支付");
        transaction().executeWithoutResult(s -> operations.delete(second.orderId(), second.version(), 1L));
        transaction().executeWithoutResult(s -> guard.requireNoPendingCashOrder("SP-GUARD"));
    }

    @Test
    void paymentDeadlineAloneDoesNotCloseAnOrder() {
        String code = "SP-EXPIRED";
        var receipt = create(code, false, 60);
        assertThat(guard.hasPendingCashOrder(code)).isTrue();
        var candidate = operations.expiredCash(null, operations.cashExpiryCutoff(), 10).stream()
                .filter(order -> order.orderNo().equals(receipt.orderNo())).findFirst().orElseThrow();
        assertThat(operations.expiredCashOrder(receipt.orderNo())).isEqualTo(candidate);
        assertThat(operations.expiredCash(null, candidate.deadline(), 10)).doesNotContain(candidate);
        assertThat(operations.expiredCash(null, candidate.deadline().plus(1, ChronoUnit.MICROS), 10)).contains(candidate);
        assertThat(operations.expiredCash(candidate, operations.cashExpiryCutoff(), 10)).doesNotContain(candidate);
        // 该隔离样本未发起支付，仅使用交易模块的关单接口推进状态。
        transaction().executeWithoutResult(s -> operations.closeExpiredCash(candidate, null));
        assertThat(reads.find(receipt.orderNo()).workflowStatus()).isEqualTo(OrderWorkflowStatus.CLOSED);
        assertThat(operations.expiredCashOrder(receipt.orderNo())).isNull();
        transaction().executeWithoutResult(s -> guard.requireNoPendingCashOrder(code));
    }

    @Test
    void releasedCashAndUncollectedCreditDoNotBlockDisable() {
        for (boolean credit : List.of(false, true)) {
            String code = credit ? "SP-CREDIT" : "SP-CASH";
            var receipt = create(code, credit);
            assertThat(guard.hasPendingCashOrder(code)).isEqualTo(!credit);
            transaction().executeWithoutResult(s -> {
                operations.lockOrder(receipt.orderNo());
                var order = reads.find(receipt.orderNo());
                operations.release(order, order.createdAt());
            });
            assertThat(reads.find(receipt.orderNo()).workflowStatus()).isEqualTo(OrderWorkflowStatus.TO_SHIP);
            transaction().executeWithoutResult(s -> guard.requireNoPendingCashOrder(code));
        }
    }

    @Test
    void rechecksAfterConcurrentCheckoutEvenWhenPreflightRanInSameSession() {
        String code = "SP-COMMIT";
        // 模拟停用方等待主档锁期间，先取得商品共享锁的另一笔交易完成提交。
        try (var pool = Executors.newSingleThreadExecutor()) {
            assertThatThrownBy(() -> transaction().executeWithoutResult(s -> {
                assertThat(guard.hasPendingCashOrder(code)).isFalse();
                try {
                    pool.submit(() -> create(code, false)).get(10, TimeUnit.SECONDS);
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
                guard.requireNoPendingCashOrder(code);
            })).isInstanceOf(BizException.class).hasMessageContaining("待支付");
        }
        transaction().executeWithoutResult(s -> {
            create("SP-ROLLBACK", false);
            assertThat(guard.hasPendingCashOrder("SP-ROLLBACK")).isTrue();
            s.setRollbackOnly();
        });
        assertThat(guard.hasPendingCashOrder("SP-ROLLBACK")).isFalse();
    }

    private TransactionTemplate transaction() {
        var tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return tx;
    }

    private OrderSubmissionReceipt create(String productCode, boolean credit) {
        return create(productCode, credit, 1);
    }

    private OrderSubmissionReceipt create(String productCode, boolean credit, int minutesAgo) {
        long id = ids.nextId();
        var amount = new BigDecimal("10.00");
        var item = new OrderSubmissionItem(id, id, id, "ZS" + id, productCode, "SKU" + id, "测试商品", "单件",
                "SINGLE", 1, 1, 1, amount, BigDecimal.ZERO, amount, "1", null, null, "件", "测试分类", null);
        var gift = new OrderSubmissionGift(id, id, "GIFT" + id, "G" + id, "测试赠品", 1, null,
                productCode + "-GIFT", "单件", "SINGLE", 1, 1, "件", "测试分类", null, null);
        var address = new OrderSubmissionAddress(1L, "隔离测试", "13000000000", "110000", "110100", "110101", "测试地址");
        var created = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(minutesAgo).truncatedTo(ChronoUnit.MICROS);
        var order = new OrderSubmissionDraft(1L, "QA-GUARD", credit ? 1L : null, credit ? "QA-CLUB" : null,
                credit ? OrderSettlementMode.CREDIT : OrderSettlementMode.CASH, hash(), hash(), hash(),
                credit ? "NET15" : null, credit ? 15 : null, null, amount, BigDecimal.ZERO, BigDecimal.ZERO,
                amount, created, credit ? null : created.plusMinutes(30), null, null, address, List.of(item),
                List.of(gift), null, null, null, credit ? id : null);
        if (credit) {
            when(verification.matches(SalesOrderNumber.fromId(id), order)).thenReturn(true);
        }
        return transaction().execute(s -> checkout.create(order));
    }

    private static String hash() {
        return UUID.randomUUID().toString().replace("-", "").repeat(2);
    }
}
