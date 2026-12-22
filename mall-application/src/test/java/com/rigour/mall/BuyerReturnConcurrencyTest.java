package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.supply.api.DispatchedGoods;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderSubmissionAddress;
import com.rigour.mall.trade.api.OrderSubmissionDraft;
import com.rigour.mall.trade.api.OrderSubmissionItem;
import com.rigour.mall.trade.api.SignedGoods;
import com.rigour.mall.trade.api.TradeCheckoutOrders;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleCommands;
import com.rigour.mall.usecase.aftersale.AfterSaleForms;
import com.rigour.mall.usecase.finance.returns.BuyerReturns;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** 隔离库通过交易和售后接口建单。模拟会员和签收边界，使用真实订单锁、事务和售后占量。 */
@Testcontainers
@ActiveProfiles("local")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "mall.trade.fulfillment.cron=-", "mall.trade.cash.expiry.cron=-"})
class BuyerReturnConcurrencyTest {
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
        properties.add("mall.dev.username", () -> "qa-buyer-return");
        properties.add("mall.dev.password", () -> password);
    }

    @Autowired TradeCheckoutOrders checkout;
    @Autowired TradeOrderReads reads;
    @Autowired IdGenerator ids;
    @Autowired PlatformTransactionManager manager;
    @Autowired AfterSaleCases cases;
    @Autowired AfterSaleCommands commands;
    @Autowired BuyerReturns returns;
    @MockitoBean CheckoutBuyerReads buyers;
    @MockitoBean DispatchedGoods dispatched;
    @MockitoBean SignedGoods signed;
    @MockitoSpyBean TradeOrderAdministration operations;

    @Test
    void waitingForExchangeMustReadTheCommittedReservationBeforeAcceptingAnotherReturn() {
        var tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        var order = tx.execute(s -> checkout.create(draft()));
        String no = order.orderNo();
        var line = reads.lines(order.orderId()).getFirst();
        long receipt = ids.nextId();
        when(buyers.findActiveBuyer(1L)).thenReturn(new CheckoutBuyer(1L, "QA-BUYER", null, null, 1));
        when(dispatched.lines(List.of(no))).thenReturn(List.of(new DispatchedGoods.Line(no, "SHIPPING", ids.nextId(),
                "SALE", line.id(), line.skuCode(), 7, 1L, 1L, "测试仓", true, 1L)));
        when(signed.lines(List.of(no))).thenReturn(List.of(new SignedGoods.Line(no, "SHIPPING", "RECEIPT", receipt,
                "SALE", line.id(), line.skuCode(), line.productName(), line.skuSpec(), 7, 7, Instant.now())));

        var items = List.of(new AfterSaleForms.Selection(receipt, 7));
        var exchange = new AfterSaleForms.Apply(AfterSaleForms.Type.EXCHANGE, "换货", null, items, List.of());
        var refund = new AfterSaleForms.Apply(AfterSaleForms.Type.RETURN_REFUND, "退货", null, items, List.of());
        // 先让换货申请占满同一签收行，直到另一事务开始申请锁才允许其提交。
        var waiting = new CountDownLatch(1);
        try (var worker = Executors.newSingleThreadExecutor()) {
            var concurrent = tx.execute(s -> {
                commands.apply(AfterSaleAccess.buyer(1L), no, UUID.randomUUID().toString(), exchange);
                doAnswer(invocation -> {
                    waiting.countDown();
                    return invocation.callRealMethod();
                }).when(operations).lockOrder(no);
                var result = worker.submit(() -> returns.apply(1L, no, UUID.randomUUID().toString(), refund));
                try {
                    assertThat(waiting.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return result;
            });
            assertThatThrownBy(() -> concurrent.get(10, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(BizException.class)
                    .hasRootCauseMessage("请勿重复选取或超过实签可申请量，请刷新");
        }
        assertThat(cases.heads(no)).hasSize(1);
        assertThat(cases.items(List.of(no))).singleElement().satisfies(item -> {
            assertThat(item.applied()).isEqualTo(7);
            assertThat(item.receiptId()).isEqualTo(receipt);
        });
    }

    private OrderSubmissionDraft draft() {
        long id = ids.nextId();
        var amount = new BigDecimal("70.00");
        var item = new OrderSubmissionItem(id, id, 1L, "ZS" + id, "PRODUCT", "SKU" + id, "测试商品", "单件",
                "SINGLE", 7, 1, 7, BigDecimal.TEN, BigDecimal.ZERO, amount, "1", null, null, "件", "测试分类", null);
        var address = new OrderSubmissionAddress(1L, "隔离测试", "13000000000", "110000", "110100", "110101", "测试地址");
        var created = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        return new OrderSubmissionDraft(1L, "QA-BUYER", null, null, OrderSettlementMode.CASH, hash(), hash(), hash(),
                null, null, null, amount, BigDecimal.ZERO, BigDecimal.ZERO, amount, created, created.plusMinutes(30),
                null, null, address, List.of(item), List.of(), null, null, null, null);
    }

    private static String hash() {
        return UUID.randomUUID().toString().replace("-", "").repeat(2);
    }
}
