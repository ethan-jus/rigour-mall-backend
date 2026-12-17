package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.supply.api.OrderFulfillment;
import com.rigour.mall.supply.api.OrderFulfillment.Create;
import com.rigour.mall.supply.api.OrderFulfillment.Line;
import com.rigour.mall.supply.api.OrderFulfillment.LineProgress;
import com.rigour.mall.supply.api.OrderFulfillment.Progress;
import com.rigour.mall.supply.api.OrderFulfillment.Stage;
import com.rigour.mall.usecase.trade.OrderFulfillmentDispatcher;
import com.rigour.mall.usecase.trade.OrderFulfillmentRelease;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 经真实 HTTP 验证俱乐部审批、采购单扣减、额度预占和建单，签约放行后独立补推仓库。 */
@Testcontainers
@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"mall.trade.fulfillment.cron=* * * * * *", "mall.trade.signatures.initial-delay-ms=3600000"})
class MiniCreditCheckoutWorkflowTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");
    @Container static final GenericContainer<?> redis = new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);
    private static final String ORDERS = "/api/mini/v1/trade/orders";
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final long BUYER = 39701L;
    private static final String OWNER_PHONE = "13800000062";
    private static final String OFFER = "SAL-1780000000201";
    private static final String ORDER_KEY = "qa-credit-submit";

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", mysql::getJdbcUrl);
        p.add("spring.datasource.username", mysql::getUsername);
        p.add("spring.datasource.password", mysql::getPassword);
        p.add("spring.data.redis.host", redis::getHost);
        p.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        p.add("spring.flyway.enabled", () -> "true");
        p.add("mall.dev.username", () -> "qa-credit-checkout");
        p.add("mall.dev.password", () -> PASSWORD);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired StringRedisTemplate tokens;
    @Autowired OrderFulfillmentRelease release;
    @Autowired OrderFulfillmentDispatcher dispatcher;
    @Autowired TradeOrderAdministration orderCommands;
    @Autowired CheckoutContracts checkoutContracts;
    @MockitoBean OrderFulfillment warehouse;
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void bindsOnlyValidApprovalAndRollsBackCreditAndCartUntilOrderIsCreated() throws Exception {
        seed();
        String token = issueMiniToken(BUYER);
        var checkout = Map.of("addressId", "39713", "settlementMode", "CREDIT", "termCode", "QA-NET30",
                "source", "CART", "items", List.of(Map.of("offerId", OFFER, "skuCode", "QA-CREDIT-SKU", "quantity", 2)));
        var explicit = new LinkedHashMap<>(checkout);
        explicit.put("clubId", "39710");
        String subjects = "/api/mini/v1/trade/order-club-options";
        String addresses = "/api/mini/v1/trade/order-address-options";
        get(401, subjects, null);
        var one = get(200, subjects, token);
        assertThat(one.get("items").size()).isEqualTo(1);
        assertThat(one.get("defaultClubId").asString()).isEqualTo("39710");
        assertThat(one.get("choiceRequired").asBoolean()).isFalse();
        var selectedAddresses = get(200, addresses, token);
        assertThat(selectedAddresses.get("clubId").asString()).isEqualTo("39710");
        assertThat(selectedAddresses.at("/items/0/addressId").asString()).isEqualTo("39713");
        assertThat(selectedAddresses.at("/items/0/receiverPhone").asString()).isEqualTo("138****0063");
        get(404, addresses + "?clubId=39799", token);

        verifyPublishedTermQuotes(token, checkout);
        post(409, ORDERS + "/quote", checkout, token, null);
        jdbc.update("UPDATE credit_payment_term_option SET contract_template_code='QA-CREDIT-TEMPLATE' WHERE id=39751");
        jdbc.update("INSERT INTO customer_club (id,club_code,name) VALUES (39760,'QA-SECOND-CREDIT-CLUB','验收第二俱乐部')");
        jdbc.update("""
                INSERT INTO customer_club_purchase_role (id,club_id,user_id,role_type,member_name,member_phone,effective_at)
                VALUES (39761,39760,39701,'MANAGER','测试采购员','13800000061',UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
        var two = get(200, subjects, token);
        assertThat(two.get("items").size()).isEqualTo(2);
        assertThat(two.get("defaultClubId").isNull()).isTrue();
        assertThat(two.get("choiceRequired").asBoolean()).isTrue();
        get(400, addresses, token);
        var noClub = post(400, ORDERS + "/quote", checkout, token, null);
        assertThat(noClub.at("/errors/0/field").asString()).isEqualTo("clubId");
        assertThat(noClub.get("detail").asString()).contains("请先选择俱乐部");
        assertThat(post(200, ORDERS + "/quote", explicit, token, null).get("clubId").asString()).isEqualTo("39710");
        post(404, ORDERS + "/quote", Map.of("addressId", "39713", "clubId", "39799", "settlementMode", "CREDIT",
                "termCode", "QA-NET30", "items", checkout.get("items")), token, null);
        jdbc.update("UPDATE customer_club_purchase_role SET deleted=1 WHERE id=39761");
        var quote = post(200, ORDERS + "/quote", checkout, token, null);
        assertThat(quote.get("clubId").asString()).isEqualTo("39710");
        assertThat(quote.at("/items/0/defaultWarehouseCode").asString()).isEqualTo("QA-CREDIT-HQ");
        assertThat(quote.get("approvalRequired").asBoolean()).isTrue();
        assertThat(quote.get("creditTermDays").asInt()).isEqualTo(30);
        assertThat(new BigDecimal(quote.get("payableAmount").asString())).isEqualByComparingTo("40.00");
        assertThat(count("SELECT COUNT(*) FROM trade_order_submission")).isZero();
        assertThat(count("SELECT COUNT(*) FROM trade_order")).isZero();
        assertThat(usedCredit()).isEqualByComparingTo("10.00");

        String quoteToken = quote.get("quoteToken").asString();
        var submission = new LinkedHashMap<>(checkout);
        submission.put("quoteToken", quoteToken);
        // 提交时必须重查成员资格。区分资格未生效和已具资格但未完成负责人验证。
        jdbc.update("UPDATE customer_club_purchase_role SET effective_at=UTC_TIMESTAMP(6) + INTERVAL 1 DAY WHERE id=39711");
        var notEffective = post(403, ORDERS, submission, token, ORDER_KEY);
        assertThat(notEffective.get("code").asString()).isEqualTo("FORBIDDEN");
        assertThat(count("SELECT COUNT(*) FROM trade_order")).isZero();
        assertThat(count("SELECT COUNT(*) FROM trade_order_submission")).isZero();
        assertThat(usedCredit()).isEqualByComparingTo("10.00");
        jdbc.update("UPDATE customer_club_purchase_role SET effective_at=UTC_TIMESTAMP(6) - INTERVAL 1 DAY WHERE id=39711");
        var missingApproval = post(403, ORDERS, submission, token, ORDER_KEY);
        assertThat(missingApproval.get("code").asString())
                .as("有效采购人缺少负责人验证，响应详情 %s，追踪号 %s", missingApproval.path("detail"), missingApproval.path("traceId"))
                .isEqualTo("ORDER_APPROVAL_TOKEN_INVALID");

        String approval = UUID.randomUUID().toString();
        seedApproval(quoteToken, approval);
        submission.put("approvalToken", approval);
        assertThat(post(403, ORDERS, submission, token, ORDER_KEY).get("code").asString())
                .isEqualTo("ORDER_APPROVAL_TOKEN_INVALID");
        jdbc.update("UPDATE trade_club_order_verification SET expires_at=UTC_TIMESTAMP(6) + INTERVAL 30 MINUTE WHERE id=39754");

        jdbc.update("UPDATE trade_cart_item SET quantity=1 WHERE id=39745");
        assertThat(post(409, ORDERS, submission, token, ORDER_KEY).get("code").asString()).isEqualTo("STATE_CONFLICT");
        assertNoCommittedOrder();
        assertThat(cartQuantity()).isEqualTo(1);

        jdbc.update("UPDATE trade_cart_item SET quantity=3 WHERE id=39745");
        jdbc.update("UPDATE credit_account SET used_amount=120.00 WHERE id=39752");
        var insufficient = post(409, ORDERS, submission, token, ORDER_KEY);
        assertThat(insufficient.get("code").asString()).isEqualTo("STATE_CONFLICT");
        assertThat(insufficient.get("detail").asString()).contains("账期额度不足", "更换支付方式");
        assertNoCommittedOrder();
        assertThat(cartQuantity()).isEqualTo(3);
        assertThat(usedCredit()).isEqualByComparingTo("120.00");

        jdbc.update("UPDATE credit_account SET used_amount=10.00 WHERE id=39752");
        // 洛阳无同城仓，总部仓在报价后暂停。允许按已确认的金额下单，不挪用郑州仓。
        jdbc.update("UPDATE supply_warehouse SET status='DISABLED' WHERE warehouse_code='QA-CREDIT-HQ'");
        var created = post(201, ORDERS, submission, token, ORDER_KEY);
        assertThat(created.get("defaultWarehouseCodes").isEmpty()).isTrue();
        assertThat(created.get("displayStatus").isNull()).isTrue();
        assertThat(created.get("paymentStatus").asString()).isEqualTo("UNPAID");
        assertThat(created.get("settlementAuthorizationStatus").asString()).isEqualTo("PENDING");
        assertThat(created.get("nextAction").asString()).isEqualTo("SIGN_CONTRACT");
        assertThat(created.at("/orderStatus").isNull()).isTrue();
        assertThat(created.at("/paymentDeadlineAt").isNull()).isTrue();
        assertThat(post(200, ORDERS, submission, token, ORDER_KEY)).isEqualTo(created);
        var confirmedClub = new LinkedHashMap<>(submission);
        confirmedClub.put("clubId", "39710");
        jdbc.update("UPDATE customer_club_purchase_role SET status='REVOKED', revoked_at=UTC_TIMESTAMP(6) WHERE id=39711");
        assertThat(post(200, ORDERS, confirmedClub, token, ORDER_KEY)).isEqualTo(created);
        assertThat(post(200, ORDERS, submission, token, ORDER_KEY)).isEqualTo(created);
        assertThat(get(200, subjects, token).get("items").isEmpty()).isTrue();
        post(403, ORDERS + "/quote", checkout, token, null);
        post(409, ORDERS, submission, token, "qa-credit-new-key");

        String orderNo = created.get("orderNo").asString();
        // 待签约期间保留未分配状态，重复提交不创建履约记录。
        assertThat(jdbc.queryForObject("SELECT default_warehouse_code FROM trade_order_item WHERE order_no=?",
                String.class, orderNo)).isNull();
        assertThat(count("SELECT COUNT(*) FROM supply_fulfillment_task")).isZero();
        long orderId = jdbc.queryForObject("SELECT id FROM trade_order WHERE order_no=?", Long.class, orderNo);
        assertThat(orderNo).isEqualTo("DD" + orderId);
        assertThat(created.get("contractNo").asString()).isEqualTo("HT" + orderId);
        assertThat(count("SELECT COUNT(*) FROM trade_order")).isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*) FROM trade_order o
                JOIN identity_user u ON u.user_no=o.user_no AND u.id=39701
                JOIN customer_club c ON c.club_code=o.club_code AND c.id=39710
                JOIN trade_club_order_verification v ON v.order_no=o.order_no AND v.buyer_no=u.user_no AND v.club_code=c.club_code
                JOIN contract_order_agreement a ON a.order_no=o.order_no AND a.club_code=c.club_code
                JOIN finance_receivable f ON f.order_no=o.order_no AND f.club_code=o.club_code
                    AND f.receivable_amount=o.payable_amount AND f.due_date=a.due_date
                    AND f.received_amount=0 AND f.status='OPEN' AND f.deleted=0
                JOIN contract_template_version t ON t.template_code=a.template_code AND t.version_no=a.template_version_no
                JOIN credit_reservation r ON r.order_no=o.order_no
                JOIN credit_movement m ON m.order_no=o.order_no
                WHERE a.signer_user_no IS NULL AND t.id=39753
                """)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM credit_reservation")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM credit_movement")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM contract_order_agreement")).isEqualTo(1);
        assertThat(usedCredit()).isEqualByComparingTo("50.00");
        assertThat(cartQuantity()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT order_no FROM trade_club_order_verification WHERE id=39754", String.class))
                .isEqualTo(orderNo);
        assertThat(jdbc.queryForObject("SELECT reserved_amount FROM credit_reservation WHERE order_no=? AND status='RESERVED'",
                BigDecimal.class, orderNo)).isEqualByComparingTo("40.00");
        assertThat(jdbc.queryForObject("SELECT after_used_amount FROM credit_movement WHERE biz_type='RESERVE' AND biz_no=?",
                BigDecimal.class, orderNo)).isEqualByComparingTo("50.00");
        assertThat(jdbc.queryForObject("SELECT status FROM contract_order_agreement WHERE order_no=?", String.class, orderNo))
                .isEqualTo("PENDING_SIGN");
        var createdAt = jdbc.queryForObject("SELECT created_at FROM trade_order WHERE id=?", LocalDateTime.class, orderId);
        var dueDate = jdbc.queryForObject("SELECT due_date FROM contract_order_agreement WHERE order_no=?", LocalDate.class, orderNo);
        assertThat(dueDate).isEqualTo(createdAt.atOffset(ZoneOffset.UTC)
                .atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDate().plusDays(30));
        String owner = issueMiniToken(39702L);
        assertThat(get(200, ORDERS, owner).get("total").asLong()).isZero();
        String managed = ORDERS + "?managed=true&clubCode=QA-CREDIT-CLUB";
        var creditSummary = get(200, managed + "&settlementMode=CREDIT&paymentStatus=UNPAID", owner).at("/items/0");
        assertThat(creditSummary.get("orderNo").asString()).isEqualTo(orderNo);
        assertThat(creditSummary.get("termCode").asString()).isEqualTo("QA-NET30");
        assertThat(creditSummary.get("creditDays").asInt()).isEqualTo(30);
        assertThat(get(200, managed, owner).at("/items/0")).isEqualTo(creditSummary);
        get(403, managed, token);
        var managedDetail = get(200, ORDERS + "/" + orderNo, owner);
        assertThat(managedDetail.get("order")).isEqualTo(creditSummary);
        assertThat(managedDetail.at("/order/mine").asBoolean()).isFalse();
        assertThat(managedDetail.path("address").isNull() || !managedDetail.has("address")).isTrue();
        assertThat(managedDetail.get("canCancel").asBoolean()).isFalse();
        jdbc.update("UPDATE customer_club_purchase_role SET deleted=1 WHERE id=39712");
        get(403, managed, owner);
        get(404, ORDERS + "/" + orderNo, owner);

        jdbc.update("UPDATE customer_club_purchase_role SET status='ACTIVE', revoked_at=NULL WHERE id=39711");
        verifyCreditRelease(orderNo, created.get("contractNo").asString(), token);
    }

    /** 使用迁移内置的三档和同一购物车，验证选项、预结算对合同版本的判断一致。 */
    private void verifyPublishedTermQuotes(String token, Map<String, ?> checkout) throws Exception {
        String options = "/api/mini/v1/trade/order-credit-options?clubId=39710";
        var request = new LinkedHashMap<String, Object>(checkout);
        request.put("clubId", "39710");
        record Term(String code, String template, int days) {}
        var terms = List.of(new Term("COD", "CT-COD", 7), new Term("NET15", "CT-15", 15),
                new Term("NET30", "CT-30", 30));
        assertThat(jdbc.update("""
                INSERT INTO contract_template_version (id,template_code,version_no,title,content_html,status)
                VALUES (39781,'CT-COD',1,'货到付款','测试七天','DRAFT'),
                       (39782,'CT-15',1,'十五天','测试十五天','DRAFT'),
                       (39783,'CT-30',1,'三十天','测试三十天','DRAFT')
                """)).isEqualTo(3);
        var drafts = get(200, options, token);
        assertThat(drafts.get("items").isEmpty()).isTrue();
        assertThat(drafts.get("defaultTermCode").asString()).isEqualTo("CASH");
        for (var term : terms) {
            request.put("termCode", term.code());
            var blocked = post(409, ORDERS + "/quote", request, token, null);
            assertThat(blocked.get("detail").asString()).contains("合同尚未生效");
        }

        assertThat(jdbc.update("""
                UPDATE contract_template_version SET status='ACTIVE', activated_at=UTC_TIMESTAMP(6) - INTERVAL 1 DAY,
                    content_html='{{合同编号}} {{订单编号}} {{账期天数}}天 {{账期到期日}} {{应付金额}} {{待确认}}'
                WHERE id IN (39781,39782,39783)
                """)).isEqualTo(3);
        jdbc.update("""
                INSERT INTO contract_template_version (id,template_code,version_no,title,content_html,status)
                VALUES (39784,'CT-30',2,'三十天修订','未生效修订','DRAFT')
                """);
        var active = get(200, options, token);
        assertThat(active.get("cashEnabled").asBoolean()).isTrue();
        assertThat(active.get("defaultTermCode").asString()).isEqualTo("NET30");
        assertThat(active.get("items").size()).isEqualTo(terms.size());
        for (int i = 0; i < terms.size(); i++) {
            var term = terms.get(i);
            var item = active.get("items").get(i);
            assertThat(item.get("termCode").asString()).isEqualTo(term.code());
            assertThat(item.get("templateCode").asString()).isEqualTo(term.template());
            assertThat(item.get("templateVersion").asInt()).isEqualTo(1);
            assertThat(item.get("creditTermDays").asInt()).isEqualTo(term.days());
            request.put("termCode", term.code());
            var startDay = LocalDate.now(ZoneId.of("Asia/Shanghai"));
            var quote = post(200, ORDERS + "/quote", request, token, null);
            var preview = quote.get("contractPreview");
            assertThat(preview.get("templateCode").asString()).isEqualTo(term.template());
            assertThat(preview.get("templateVersion").asInt()).isEqualTo(1);
            var due = LocalDate.parse(preview.get("estimatedDueDate").asString());
            assertThat(due.minusDays(term.days())).isBetween(startDay, LocalDate.now(ZoneId.of("Asia/Shanghai")));
            assertThat(preview.get("content").asString()).contains("下单后生成", term.days() + "天",
                    due + "（预计）", "¥40.00", "{{待确认}}").doesNotContain("未生效修订");
            assertThat(preview.at("/unresolvedVariables/0").asString()).isEqualTo("待确认");
            assertThat(quote.get("termCode").asString()).isEqualTo(term.code());
            assertThat(quote.get("creditTermDays").asInt()).isEqualTo(term.days());
            assertThat(quote.get("quoteToken").asString()).isNotBlank();
            assertQuoteHasNoSideEffects();
        }

        // 默认档仅剩新版草稿，另两档仍可选。旧的明确选择必须拒绝，不能静默改成现金。
        assertThat(jdbc.update("UPDATE contract_template_version SET status='RETIRED' WHERE id=39783")).isOne();
        var fallback = get(200, options, token);
        assertThat(fallback.get("defaultTermCode").asString()).isEqualTo("CASH");
        assertThat(fallback.get("items").size()).isEqualTo(2);
        assertThat(fallback.at("/items/0/termCode").asString()).isEqualTo("COD");
        assertThat(fallback.at("/items/1/termCode").asString()).isEqualTo("NET15");
        request.put("termCode", "NET30");
        post(409, ORDERS + "/quote", request, token, null);
        request.remove("termCode");
        request.put("settlementMode", "CASH");
        var cash = post(200, ORDERS + "/quote", request, token, null);
        assertThat(cash.get("contractPreview").isNull()).isTrue();
        assertThat(cash.get("termCode").isNull()).isTrue();
        assertThat(cash.get("creditTermDays").isNull()).isTrue();
        assertQuoteHasNoSideEffects();
    }

    private void assertQuoteHasNoSideEffects() {
        assertThat(count("SELECT COUNT(*) FROM trade_order_submission")).isZero();
        assertThat(count("SELECT COUNT(*) FROM trade_order")).isZero();
        assertThat(count("SELECT COUNT(*) FROM credit_reservation")).isZero();
        assertThat(count("SELECT COUNT(*) FROM credit_movement")).isZero();
        assertThat(count("SELECT COUNT(*) FROM contract_order_agreement")).isZero();
        assertThat(count("SELECT COUNT(*) FROM finance_receivable")).isZero();
        assertThat(usedCredit()).isEqualByComparingTo("10.00");
        assertThat(cartQuantity()).isEqualTo(3);
    }

    private void verifyCreditRelease(String orderNo, String contractNo, String token) throws Exception {
        verifyNoInteractions(warehouse);
        assertThat(orderCommands.awaitingSignature(null, 50)).containsExactly(orderNo);
        assertThat(orderCommands.awaitingSignature(orderNo, 50)).isEmpty();
        assertThat(checkoutContracts.signedOrders(List.of(orderNo))).isEmpty();
        assertThatThrownBy(() -> release.releaseCredit(orderNo, contractNo)).isInstanceOf(BizException.class);

        // 验签由签约模块负责，此处只在隔离库写入签署事实，缺原件或占额不全均不得交仓。
        jdbc.update("""
                UPDATE contract_order_agreement SET status='SIGNED', signed_at=UTC_TIMESTAMP(6),
                    signer_user_no='QA-CREDIT-BUYER'
                WHERE order_no=? AND contract_no=?
                """, orderNo, contractNo);
        assertThatThrownBy(() -> release.releaseCredit(orderNo, contractNo)).isInstanceOf(BizException.class);
        jdbc.update("""
                UPDATE contract_order_agreement SET signed_pdf=JSON_OBJECT('file_key',?,'url','')
                WHERE order_no=? AND contract_no=?
                """, "mall/private/contracts/" + contractNo + ".pdf", orderNo, contractNo);
        assertThatThrownBy(() -> release.releaseCredit(orderNo, "OTHER")).isInstanceOf(BizException.class);
        jdbc.update("UPDATE contract_order_agreement SET signer_user_no='QA-CREDIT-OWNER' WHERE order_no=?", orderNo);
        assertThatThrownBy(() -> release.releaseCredit(orderNo, contractNo)).isInstanceOf(BizException.class);
        jdbc.update("UPDATE contract_order_agreement SET signer_user_no='QA-CREDIT-BUYER' WHERE order_no=?", orderNo);
        jdbc.update("UPDATE credit_reservation SET reserved_amount=39.99 WHERE order_no=?", orderNo);
        assertThatThrownBy(() -> release.releaseCredit(orderNo, contractNo)).isInstanceOf(BizException.class);
        assertThat(count("SELECT COUNT(*) FROM trade_order WHERE status='PENDING_SIGN'")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM trade_order_admin_request WHERE action_code='CREATE_FULFILLMENT'")).isZero();
        assertThat(dispatcher.dispatch(orderNo)).isFalse();
        verifyNoInteractions(warehouse);

        jdbc.update("UPDATE credit_reservation SET reserved_amount=40 WHERE order_no=?", orderNo);
        long item = jdbc.queryForObject("SELECT id FROM trade_order_item WHERE order_no=?", Long.class, orderNo);
        assertThat(checkoutContracts.signedOrders(List.of(orderNo))).containsExactly(new CheckoutContracts.SignedOrder(orderNo, contractNo));
        // 模拟仓库已按请求键建单但首次应答丢失，重试必须复用原键、原明细。缺货也算接单成功。
        var accepted = new ConcurrentHashMap<String, Progress>();
        when(warehouse.createFulfillment(any(Create.class))).thenAnswer(call -> {
            Create request = call.getArgument(0);
            var previous = accepted.putIfAbsent(request.requestKey(), new Progress(orderNo, Stage.WAITING_STOCK,
                    List.of(new LineProgress("SALE", item, "QA-CREDIT-TASK", "QA-CREDIT-HQ", 2, 1, 1, 0, "QA-URGENT"))));
            if (previous == null) throw new IllegalStateException("仓库应答超时");
            return previous;
        });
        assertThat(release.releaseCredit(orderNo, contractNo)).isTrue();
        assertThat(orderCommands.awaitingSignature(null, 50)).isEmpty();
        assertThat(release.releaseCredit(orderNo, contractNo)).isFalse();
        assertThatThrownBy(() -> release.releaseCredit(orderNo, "OTHER")).isInstanceOf(BizException.class);
        assertThat(count("SELECT COUNT(*) FROM trade_order WHERE status='TO_SHIP'")).isOne();

        // 即使签约已放行，缺仓时也不能发送不完整的接单请求。
        assertThat(orderCommands.pendingFulfillments(null, 50)).containsExactly(orderNo);
        verifyNoInteractions(warehouse);
        // 总部仓恢复后由真实调度线程补齐默认仓，首次超时后再次接单并提交回执。
        jdbc.update("UPDATE supply_warehouse SET status='ENABLED' WHERE warehouse_code='QA-CREDIT-HQ'");
        await().atMost(Duration.ofSeconds(10)).until(() -> orderCommands.pendingFulfillments(null, 50).isEmpty());
        assertThat(jdbc.queryForObject("SELECT default_warehouse_code FROM trade_order_item WHERE order_no=?",
                String.class, orderNo)).isEqualTo("QA-CREDIT-HQ");
        assertThat(dispatcher.dispatch(orderNo)).isFalse();
        assertThat(orderCommands.pendingFulfillments(null, 50)).isEmpty();
        assertThat(accepted).containsOnlyKeys("release-" + orderNo);
        assertThat(jdbc.queryForObject("""
                SELECT JSON_UNQUOTE(result_json) FROM trade_order_admin_request
                WHERE actor_id=0 AND action_code='CREATE_FULFILLMENT' AND request_key=? AND deleted=0
                """, String.class, orderNo)).isEqualTo("WAITING_STOCK");
        var command = ArgumentCaptor.forClass(Create.class);
        verify(warehouse, times(2)).createFulfillment(command.capture());
        assertThat(command.getAllValues()).containsOnly(command.getValue());
        assertThat(command.getValue().orderNo()).isEqualTo(orderNo);
        assertThat(command.getValue().requestKey()).isEqualTo("release-" + orderNo);
        assertThat(command.getValue().lines()).containsExactly(new Line("SALE", item, "QA-CREDIT-SKU", "QA-CREDIT-HQ", 2));
        assertThat(count("SELECT COUNT(*) FROM trade_order WHERE status='TO_SHIP'")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM trade_order_status_log WHERE to_status='TO_SHIP'")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM finance_receivable WHERE status='OPEN' AND received_amount=0")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM credit_movement")).isEqualTo(1);
        assertThat(usedCredit()).isEqualByComparingTo("50.00");
        var detail = get(200, ORDERS + "/" + orderNo, token);
        assertThat(detail.at("/order/orderStatus").asString()).isEqualTo("PENDING_OUTBOUND");
        assertThat(detail.at("/order/paymentStatus").asString()).isEqualTo("UNPAID");
        assertThat(detail.get("canApplyInvoice").asBoolean()).isFalse();
        assertThat(detail.toString()).doesNotContain("QA-URGENT", "QA-CREDIT-TASK");
        verifyNoMoreInteractions(warehouse);
    }

    private String issueMiniToken(long userId) {
        byte[] opaque = new byte[32];
        new SecureRandom().nextBytes(opaque);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(opaque);
        tokens.opsForValue().set("rigour:mall:auth:mini:token:" + token, userId + "|1", Duration.ofMinutes(20));
        return token;
    }

    private JsonNode get(int expected, String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(20));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        var response = http.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("HTTP trace %s", response.headers().firstValue("X-Trace-Id")).isEqualTo(expected);
        return json.readTree(response.body());
    }

    private JsonNode post(int expected, String path, Map<String, ?> body, String token, String key) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(20)).header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("HTTP trace %s", response.headers().firstValue("X-Trace-Id")).isEqualTo(expected);
        return json.readTree(response.body());
    }

    private void assertNoCommittedOrder() {
        assertThat(count("SELECT COUNT(*) FROM finance_receivable")).isZero();
        assertThat(count("SELECT COUNT(*) FROM trade_order")).isZero();
        assertThat(count("SELECT COUNT(*) FROM trade_order_submission")).isZero();
        assertThat(count("SELECT COUNT(*) FROM credit_reservation")).isZero();
        assertThat(count("SELECT COUNT(*) FROM contract_order_agreement")).isZero();
        assertThat(jdbc.queryForObject("SELECT order_no FROM trade_club_order_verification WHERE id=39754", String.class)).isNull();
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private BigDecimal usedCredit() {
        return jdbc.queryForObject("SELECT used_amount FROM credit_account WHERE id=39752", BigDecimal.class);
    }

    private int cartQuantity() {
        return jdbc.queryForObject("SELECT quantity FROM trade_cart_item WHERE id=39745", Integer.class);
    }

    private void seedApproval(String quoteToken, String approvalToken) throws Exception {
        var sha256 = MessageDigest.getInstance("SHA-256");
        var hex = HexFormat.of();
        jdbc.update("""
                INSERT INTO trade_club_order_verification
                    (id,club_code,target_phone,challenge_no,code_hash,status,verified_at,expires_at,
                     buyer_no,checkout_token_hash,approval_token_hash)
                VALUES (39754,'QA-CREDIT-CLUB',?,'QA-CREDIT-CHALLENGE','only-test-fixture','VERIFIED',
                        UTC_TIMESTAMP(6) - INTERVAL 5 MINUTE,UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE,'QA-CREDIT-BUYER',?,?)
                """, OWNER_PHONE, hex.formatHex(sha256.digest(quoteToken.getBytes(StandardCharsets.UTF_8))),
                hex.formatHex(sha256.digest(approvalToken.getBytes(StandardCharsets.UTF_8))));
    }

    private void seed() {
        jdbc.update("""
                INSERT INTO iam_unit (id,code,name,kind)
                VALUES (39771,'QA-CREDIT-HQ','账期验收总部仓','WAREHOUSE'),
                       (39772,'QA-CREDIT-ZZ','账期验收郑州仓','WAREHOUSE'),
                       (39773,'QA-CREDIT-LY','账期验收洛阳仓','WAREHOUSE')
                """);
        jdbc.update("""
                INSERT INTO supply_warehouse (id,warehouse_code,name,warehouse_type,iam_unit_id,province_code,city_code,status)
                VALUES (39774,'QA-CREDIT-HQ','账期验收总部仓','HQ',39771,'110000','110100','ENABLED'),
                       (39775,'QA-CREDIT-ZZ','账期验收郑州仓','REGIONAL',39772,'410000','410100','ENABLED'),
                       (39776,'QA-CREDIT-LY','账期验收洛阳仓','REGIONAL',39773,'410000','410300','DISABLED')
                """);
        jdbc.update("""
                INSERT INTO supply_fulfillment_policy (id,policy_version,hq_only_categories_json,effective_at)
                VALUES (39777,'QA-CREDIT-ROUTE',JSON_ARRAY(),UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
        jdbc.update("""
                INSERT INTO identity_user (id,user_no,display_name,verified_phone,phone_verified_at)
                VALUES (39701,'QA-CREDIT-BUYER','测试采购员','13800000061',UTC_TIMESTAMP(6)),
                       (39702,'QA-CREDIT-OWNER','测试负责人',?,UTC_TIMESTAMP(6))
                """, OWNER_PHONE);
        jdbc.update("INSERT INTO customer_club (id,club_code,name) VALUES (39710,'QA-CREDIT-CLUB','验收台球俱乐部')");
        jdbc.update("""
                INSERT INTO customer_club_purchase_role (id,club_id,user_id,role_type,member_name,member_phone,effective_at)
                VALUES (39711,39710,39701,'MANAGER','测试采购员','13800000061',UTC_TIMESTAMP(6) - INTERVAL 1 DAY),
                       (39712,39710,39702,'OWNER','测试负责人',?,UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """, OWNER_PHONE);
        jdbc.update("""
                INSERT INTO customer_club_address
                    (id,club_id,receiver_name,receiver_phone,province_code,city_code,district_code,detail_address)
                VALUES (39713,39710,'测试收货人','13800000063','410000','410300','410311','俱乐部测试地址')
                """);
        jdbc.update("""
                INSERT INTO catalog_category (id, code, name, status, published)
                VALUES (39720, 'QA-CREDIT-CAT', '测试台球耗材', 'ENABLED', 1)
                """);
        jdbc.update("""
                INSERT INTO catalog_spu (id,code,name,category_code,master_status)
                VALUES (39721,'QA-CREDIT-SPU','测试止滑巧粉','QA-CREDIT-CAT','ACTIVE')
                """);
        jdbc.update("""
                INSERT INTO catalog_sku (id,product_code,sku_code,spec_summary,base_price,pieces_per_box,sale_uom,min_sale_qty)
                VALUES (39731,'QA-CREDIT-SPU','QA-CREDIT-SKU','绿色单粒',20.00,1,'PIECE',1)
                """);
        jdbc.update("""
                INSERT INTO catalog_listing
                    (id,sale_product_no,channel_code,product_code,sku_code,display_title,sale_price,
                     status,sale_unit_mode,box_qty,case_pack_qty,description,first_published_at,published_at)
                VALUES (39741,?,'MINI_PROGRAM','QA-CREDIT-SPU','QA-CREDIT-SKU',
                        '测试止滑巧粉',20.00,'ON_SALE','SINGLE',1,1,'测试单个售卖',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, OFFER);
        jdbc.update("""
                INSERT INTO trade_cart_item (id,user_no,club_code,sale_product_no,sku_code,quantity)
                VALUES (39745,'QA-CREDIT-BUYER','QA-CREDIT-CLUB',?,'QA-CREDIT-SKU',3)
                """, OFFER);
        jdbc.update("INSERT INTO credit_payment_term_option (id,term_code,term_name,credit_days) VALUES (39751,'QA-NET30','测试30天账期',30)");
        jdbc.update("""
                INSERT INTO credit_account (id,club_code,credit_limit,used_amount,frozen_amount)
                VALUES (39752,'QA-CREDIT-CLUB',150,10,20)
                """);
        jdbc.update("""
                INSERT INTO contract_template_version (id,template_code,version_no,title,content_html,status,activated_at)
                VALUES (39753,'QA-CREDIT-TEMPLATE',1,'验收账期合同','<p>验收合同</p>','ACTIVE',UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
    }
}
