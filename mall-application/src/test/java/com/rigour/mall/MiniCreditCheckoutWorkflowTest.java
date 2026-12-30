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
import com.rigour.mall.contract.api.TemplateManagement;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.usecase.trade.checkout.SignedContractArchive;
import com.rigour.mall.usecase.trade.view.ContractSections;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.rigour.mall.integration.sms.OrderApprovalSms;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import java.time.Instant;
import javax.imageio.ImageIO;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderSubmissionAddress;
import com.rigour.mall.trade.api.OrderSubmissionDraft;
import com.rigour.mall.trade.api.OrderSubmissionItem;
import com.rigour.mall.trade.api.TradeCheckoutOrders;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import org.springframework.transaction.support.TransactionTemplate;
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
import com.rigour.mall.usecase.trade.CreditReminderDelivery;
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

/** 经真实 HTTP 验证俱乐部审批、购物车扣减、应收和建单，签约放行后独立补推仓库。 */
@Testcontainers
@ActiveProfiles("local")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"mall.trade.fulfillment.cron=* * * * * *", "mall.trade.signatures.initial-delay-ms=3600000"})
class MiniCreditCheckoutWorkflowTest {
    @Container static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.13.1");
    @Container static final GenericContainer<?> redis = new GenericContainer<>("redis:8.2.11").withExposedPorts(6379);
    private static final String ORDERS = "/api/mini/v1/trade/orders";
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final long BUYER = 39701L;
    private static final String OWNER_PHONE = "13800000062";
    private static final String OFFER = "ZS39741";
    private static final java.security.KeyPair KEYS = keys();
    private static java.security.KeyPair keys() {
        try {
            return java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
    private static final String ORDER_KEY = "qa-credit-submit";

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry p) {
        p.add("mall.contract.receipt-private-key", () -> Base64.getEncoder().encodeToString(KEYS.getPrivate().getEncoded()));
        p.add("mall.contract.receipt-public-key", () -> Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded()));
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
    @Autowired TemplateManagement templates;
    @Autowired TradeCheckoutOrders checkoutOrders;
    @Autowired TradeCheckoutOrders.SignedCreditVerification signatures;
    @Autowired TransactionTemplate tx;
    @Autowired com.rigour.mall.usecase.trade.CashPaymentPreparation cashPayments;
    @MockitoSpyBean com.rigour.mall.finance.api.ledger.OrderReceivables cashBills;
    @MockitoBean OrderFulfillment warehouse;
    @MockitoBean OrderApprovalSms sms;
    @MockitoSpyBean com.rigour.mall.credit.api.CreditInbox inbox;
    @Autowired CreditReminderDelivery reminders;
    @MockitoBean FileStorage files;
    @MockitoSpyBean CosObjectStorage storage;
    @MockitoSpyBean SignedContractArchive archive;
    @MockitoSpyBean com.rigour.mall.usecase.trade.CreditReminderCalendar reminderCalendar;
    @MockitoSpyBean com.rigour.mall.credit.api.PaymentTerms paymentTerms;
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void bindsOnlyValidApprovalAndRollsBackCreditAndCartUntilOrderIsCreated() throws Exception {
        seed();
        when(sms.ready()).thenReturn(true);
        // 给本次报价绑定有章的版本。仅替换隔离环境的对象存储，仍走真实签署归档和合同接口。
        String sealKey = "contract/2026/12/16/test.png";
        jdbc.update("UPDATE contract_template_version SET seller_name='签约供货方',seal_image=JSON_OBJECT('file_key',?,'url','') WHERE id=39753", sealKey);
        org.mockito.Mockito.doReturn(true).when(storage).privateFilesConfigured();
        var stamp = new BufferedImage(160, 160, BufferedImage.TYPE_INT_ARGB);
        var pen = stamp.createGraphics();
        pen.setColor(java.awt.Color.RED);
        pen.drawOval(10, 10, 140, 140);
        pen.dispose();
        org.mockito.Mockito.doAnswer(call -> {
            ImageIO.write(stamp, "png", call.getArgument(1, java.io.OutputStream.class));
            return null;
        }).when(storage).readContractSeal(org.mockito.ArgumentMatchers.eq(sealKey), any());
        org.mockito.Mockito.doReturn("https://files.invalid/order-seal").when(storage).signPrivateGet(sealKey);
        var sealOffline = new java.util.concurrent.atomic.AtomicBoolean();
        var quoteDeadlines = new java.util.concurrent.CopyOnWriteArrayList<Instant>();
        org.mockito.Mockito.doAnswer(call -> {
            if (sealOffline.get()) throw new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "测试签发失败");
            quoteDeadlines.add(call.getArgument(1, Instant.class));
            return "https://files.invalid/quote-seal";
        }).when(storage).signQuoteSeal(org.mockito.ArgumentMatchers.eq(sealKey), any());
        var archivedFiles = new java.util.concurrent.ConcurrentHashMap<FileStorage.Owner, List<FileStorage.Metadata>>();
        when(files.list(any())).thenAnswer(call -> archivedFiles.getOrDefault(call.getArgument(0), List.of()));
        when(files.upload(any(), any())).thenAnswer(call -> {
            var upload = call.getArgument(0, FileStorage.Upload.class);
            assertThat(upload.bucket()).isEqualTo(FileStorage.Bucket.PRIVATE);
            assertThat(upload.uploaderId()).isEqualTo(BUYER);
            var bytes = call.getArgument(1, java.io.InputStream.class).readAllBytes();
            assertThat(bytes.length).isEqualTo(upload.size());
            var saved = new FileStorage.Metadata(10L, upload.bucket(), "private/" + UUID.randomUUID() + "/" + upload.originalName(),
                    upload.originalName(), upload.mimeType(), bytes.length,
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), upload.uploader(),
                    upload.uploaderId(), Instant.EPOCH);
            org.mockito.Mockito.doReturn("https://files.invalid/archive/" + saved.sha256())
                    .when(storage).signPrivateGet(saved.objectKey());
            archivedFiles.computeIfAbsent(upload.owner(), ignored -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(saved);
            return saved;
        });
        String token = issueMiniToken(BUYER);
        var checkout = Map.of("addressId", "39713", "settlementMode", "CREDIT", "termCode", "ZQ39751",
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

        // 当次授权由本人报价和负责人验证码确定，独立长期授权表不预置资料。
        verifyPublishedTermQuotes(token, checkout);
        post(409, ORDERS + "/quote", checkout, token, null);
        // 已发布但未到生效时间的合同同样不可用。有效样本和边界留出明确间隔。
        jdbc.update("UPDATE contract_template_version SET status='ACTIVE',activated_at=UTC_TIMESTAMP(6) + INTERVAL 1 DAY WHERE id=39753");
        assertThat(post(409, ORDERS + "/quote", checkout, token, null).path("detail").asString()).contains("合同尚未生效");
        assertQuoteHasNoSideEffects();
        jdbc.update("UPDATE contract_template_version SET activated_at=UTC_TIMESTAMP(6) - INTERVAL 1 DAY WHERE id=39753");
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
                "termCode", "ZQ39751", "items", checkout.get("items")), token, null);
        jdbc.update("UPDATE customer_club_purchase_role SET deleted=1 WHERE id=39761");
        jdbc.update("UPDATE credit_risk_policy SET cash_discount_enabled=1,cash_discount=7.25,default_club_limit=1,"
                + "warn_before_days=30 WHERE policy_version='ORDER-WARNING'");
        var original = jdbc.queryForObject("SELECT content_html FROM contract_template_version WHERE id=39753", String.class);
        jdbc.update("UPDATE contract_template_version SET content_html=? WHERE id=39753",
                "合同条款\n\n本单成交明细\n{{俱乐部名称}} {{用户姓名}} {{联系电话}} {{商品明细}} {{商品数量}} {{品类}} {{已收金额}} {{未付金额}} {{收货地址}}");
        var preview = post(200, ORDERS + "/quote", checkout, token, null).get("contractPreview");
        assertThat(preview.at("/sections/terms").asString()).startsWith("合同条款\n\n本单成交明细\n验收台球俱乐部")
                .contains("138****0063").doesNotContain("{{", "13800000063");
        assertThat(preview.get("content").asString()).contains("验收台球俱乐部", "测试采购员", "138****0063",
                "测试止滑巧粉", "测试台球耗材", "¥0.00", "俱乐部测试地址").doesNotContain("{{", "13800000063");
        assertThat(preview.get("signable").asBoolean()).isTrue();
        assertThat(preview.path("sealUrl").asString()).isEqualTo("https://files.invalid/quote-seal");
        jdbc.update("UPDATE contract_template_version SET content_html='{{签署时间}} {{签收时间}} {{自动签收小时}}' WHERE id=39753");
        var future = post(200, ORDERS + "/quote", checkout, token, null).get("contractPreview");
        assertThat(future.get("signable").asBoolean()).isFalse();
        assertThat(future.get("unresolvedVariables").size()).isEqualTo(3);
        assertQuoteHasNoSideEffects();
        jdbc.update("UPDATE contract_template_version SET content_html=? WHERE id=39753", original);
        var quote = post(200, ORDERS + "/quote", checkout, token, null);
        assertThat(quote.get("clubId").asString()).isEqualTo("39710");
        assertThat(quote.at("/items/0/defaultWarehouseCode").asString()).isEqualTo("QA-CREDIT-HQ");
        assertThat(quote.get("approvalRequired").asBoolean()).isTrue();
        assertThat(quote.get("creditTermDays").asInt()).isEqualTo(30);
        assertThat(quote.at("/contractPreview/content").asString()).contains("提前 30 天")
                .doesNotContain("归属部门", "已用金额", "额度上限", "¥150.00");
        // 基础现金折扣不参与账期结算，既有授信不参与报价。
        jdbc.update("UPDATE credit_risk_policy SET cash_discount_enabled=0 WHERE policy_version='ORDER-WARNING'");
        assertThat(new BigDecimal(quote.get("payableAmount").asString())).isEqualByComparingTo("40.00");
        assertThat(count("SELECT COUNT(*) FROM trade_order_submission")).isZero();
        assertThat(count("SELECT COUNT(*) FROM trade_order")).isZero();
        assertThat(usedCredit()).isEqualByComparingTo("10.00");

        // 直接调用交易模块，即便有合法预留编号、档位和足额授信，未签合同也不得生成任何单据。
        var unsigned = creditDraft(39795L, LocalDateTime.now(ZoneOffset.UTC), "a".repeat(64));
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> checkoutOrders.create(unsigned)))
                .isInstanceOf(BizException.class).hasMessageContaining("账期合同未签署");
        assertQuoteHasNoSideEffects();

        String quoteToken = quote.get("quoteToken").asString();
        String renew = ORDERS + "/quote/contract-seal";
        var request = Map.of("order", checkout, "quoteToken", quoteToken);
        post(401, renew, request, null, null);
        assertThat(post(409, renew, request, issueMiniToken(39702L), null).path("code").asString())
                .isEqualTo("QUOTE_SCOPE_MISMATCH");
        post(409, renew, Map.of("order", checkout, "quoteToken", "expired"), token, null);
        var deadline = Instant.parse(quote.get("expiresAt").asString());
        assertThat(quoteDeadlines.getLast()).isEqualTo(deadline);
        int signedBefore = quoteDeadlines.size();
        var link = post(200, renew, request, token, null);
        assertThat(link.size()).isOne();
        assertThat(link.path("sealUrl").asString()).isEqualTo("https://files.invalid/quote-seal");
        assertThat(quoteDeadlines).hasSize(signedBefore + 1);
        assertThat(quoteDeadlines.getLast()).isEqualTo(deadline);
        sealOffline.set(true);
        var unavailable = post(200, ORDERS + "/quote", checkout, token, null).get("contractPreview");
        assertThat(unavailable.path("sealUrl").isNull()).isTrue();
        assertThat(unavailable.path("sealUnavailable").asBoolean()).isTrue();
        assertThat(unavailable.path("signable").asBoolean()).isTrue();
        post(503, renew, request, token, null);
        sealOffline.set(false);
        assertThat(post(200, renew, request, token, null)).isEqualTo(link);
        assertThat(quoteDeadlines.getLast()).isEqualTo(deadline);
        assertQuoteHasNoSideEffects();
        var submission = new LinkedHashMap<>(checkout);
        submission.put("quoteToken", quoteToken);
        // 提交时必须重查成员资格。区分资格未生效和已具资格但未完成负责人验证。
        jdbc.update("UPDATE customer_club_purchase_role SET effective_at=UTC_TIMESTAMP(6) + INTERVAL 1 DAY WHERE id=39711");
        assertThat(post(403, renew, request, token, null).path("detail").asString()).contains("账期权限");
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

        assertThat(post(409, ORDERS, submission, token, ORDER_KEY).get("detail").asString()).contains("手写签署");
        var digest = quote.at("/contractPreview/agreementDigest").asString();
        assertThat(digest).matches("[a-f0-9]{64}");
        submission.put("creditSignature", Map.of("agreementDigest", "0".repeat(64), "signaturePngBase64", "invalid"));
        post(409, ORDERS, submission, token, ORDER_KEY);
        submission.put("creditSignature", Map.of("agreementDigest", digest, "signaturePngBase64", "invalid"));
        post(400, ORDERS, submission, token, ORDER_KEY);
        assertQuoteHasNoSideEffects();
        // 本店签署人缺失时不得用其他店的姓名或收货人代签，旧验证码和签名也不能沿用。
        jdbc.update("UPDATE customer_club_purchase_role SET member_name=' ' WHERE id=39711");
        post(409, ORDERS, submission, token, ORDER_KEY);
        post(409, renew, request, token, null);
        var revoked = post(200, ORDERS + "/quote", checkout, token, null).get("contractPreview");
        assertThat(revoked.get("signable").asBoolean()).isFalse();
        assertThat(revoked.get("sealUnavailable").asBoolean()).isFalse();
        assertThat(revoked.get("sealUrl").isNull()).isTrue();
        jdbc.update("UPDATE customer_club_purchase_role SET member_name='变更后经办人' WHERE id=39711");
        post(409, ORDERS, submission, token, ORDER_KEY);
        jdbc.update("UPDATE customer_club_purchase_role SET member_name='测试采购员' WHERE id=39711");
        jdbc.update("UPDATE contract_template_version SET title='新合同' WHERE id=39753");
        post(409, ORDERS, submission, token, ORDER_KEY);
        jdbc.update("UPDATE contract_template_version SET title='验收账期合同' WHERE id=39753");
        submission.put("creditSignature", Map.of("agreementDigest", digest, "signaturePngBase64", testInk()));
        // 合同引用的动态变量变化后必须重新确认正文，不能复用旧签名。
        jdbc.update("UPDATE credit_risk_policy SET warn_before_days=3 WHERE policy_version='ORDER-WARNING'");
        assertThat(post(409, ORDERS, submission, token, ORDER_KEY).get("detail").asString()).contains("合同或签约信息已变化");
        jdbc.update("UPDATE credit_risk_policy SET warn_before_days=30 WHERE policy_version='ORDER-WARNING'");
        // 旧账户只剩 0 元也不改变本单报价和签署，后续用同一报价完成下单。
        jdbc.update("UPDATE credit_account SET credit_limit=30 WHERE id=39752");
        // 与模板变更一样，在独立的失败验证阶段拦截已更名的成交单位，不让旧授权参与后续真实验证流程。
        jdbc.update("UPDATE sys_dict_item SET item_label='新单位' WHERE dict_code='product_unit' AND item_code='件'");
        assertThat(post(409, ORDERS, submission, token, ORDER_KEY).get("detail").asString()).contains("合同或签约信息已变化");
        jdbc.update("UPDATE sys_dict_item SET item_label='件' WHERE dict_code='product_unit' AND item_code='件'");
        assertQuoteHasNoSideEffects();
        verifyNoInteractions(files);
        jdbc.update("UPDATE trade_cart_item SET quantity=1 WHERE id=39745");
        assertThat(post(409, ORDERS, submission, token, ORDER_KEY).get("code").asString()).isEqualTo("STATE_CONFLICT");
        assertNoCommittedOrder();
        assertThat(cartQuantity()).isEqualTo(1);

        jdbc.update("UPDATE trade_cart_item SET quantity=3 WHERE id=39745");
        // 不使用预置验证码成交。真实 HTTP 发起授权和校验，短信仅发送到进程内替身。
        String checks = "/api/mini/v1/trade/order-approvals/";
        var sent = post(200, checks + "send", Map.of("order", checkout, "quoteToken", quoteToken), token, null);
        var code = ArgumentCaptor.forClass(String.class);
        var challenge = sent.get("challengeNo").asString();
        var minutes = ArgumentCaptor.forClass(Integer.class);
        verify(sms).send(org.mockito.ArgumentMatchers.eq(OWNER_PHONE), org.mockito.ArgumentMatchers.eq(challenge),
                code.capture(), minutes.capture());
        assertThat(minutes.getValue()).isBetween(1, 15);
        assertThat(Instant.parse(sent.get("expiresAt").asString())).isBeforeOrEqualTo(Instant.parse(quote.get("expiresAt").asString()));
        assertThat(sent.has("code")).isFalse();
        assertThat(sent.get("maskedPhone").asString()).isEqualTo("138****0062");
        var duplicate = post(200, checks + "send", Map.of("order", checkout, "quoteToken", quoteToken), token, null);
        assertThat(duplicate.get("challengeNo")).isEqualTo(sent.get("challengeNo"));
        assertThat(duplicate.get("expiresAt")).isEqualTo(sent.get("expiresAt"));
        String incorrect = (code.getValue().startsWith("0") ? "1" : "0") + code.getValue().substring(1);
        var denied = post(403, checks + "verify", Map.of("order", checkout, "quoteToken", quoteToken,
                "challengeNo", challenge, "code", incorrect), token, null);
        assertThat(denied.path("code").asString()).isEqualTo("ORDER_APPROVAL_TOKEN_INVALID");
        assertThat(denied.has("approvalToken")).isFalse();
        var granted = post(200, checks + "verify", Map.of("order", checkout, "quoteToken", quoteToken,
                "challengeNo", challenge, "code", code.getValue()), token, null);
        assertThat(granted.get("expiresAt")).isEqualTo(sent.get("expiresAt"));
        awaitVerificationTime(challenge);
        submission.put("approvalToken", granted.get("approvalToken").asString());
        assertQuoteHasNoSideEffects();
        resultFor(token, ORDER_KEY, 404);
        // 洛阳无同城仓，总部仓在报价后暂停。允许按已确认的金额下单，不挪用郑州仓。
        jdbc.update("UPDATE supply_warehouse SET status='DISABLED' WHERE warehouse_code='QA-CREDIT-HQ'");
        // 报价后出现待生效版仍能进入签署。模拟文件归档期间换版，建单事务必须拒绝旧报价并清理本次文件。
        jdbc.update("""
                INSERT INTO contract_template_version (id,template_code,version_no,title,content_html,status)
                VALUES (39791,'MB39751',2,'修订版','第二版正文','DRAFT')
                """);
        org.mockito.Mockito.doAnswer(call -> {
            var stored = call.callRealMethod();
            jdbc.update("UPDATE contract_template_version SET status='RETIRED' WHERE id=39753");
            jdbc.update("""
                    UPDATE contract_template_version SET status='ACTIVE',activated_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND
                    WHERE id=39791
                    """);
            return stored;
        }).when(archive).store(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong(), any(), any(), any(), any());
        post(409, ORDERS, submission, token, ORDER_KEY);
        verify(archive).discard(any(), any());
        assertNoCommittedOrder();
        assertThat(cartQuantity()).isEqualTo(3);
        post(409, renew, request, token, null);
        var nextQuote = post(200, ORDERS + "/quote", checkout, token, null);
        var refreshed = nextQuote.path("contractPreview");
        assertThat(post(200, renew, Map.of("order", checkout, "quoteToken", nextQuote.path("quoteToken").asString()),
                token, null).path("sealUrl").isNull()).isTrue();
        assertThat(refreshed.path("templateVersion").asInt()).isEqualTo(2);
        assertThat(refreshed.path("content").asString()).contains("第二版正文");
        assertThat(refreshed.path("sealUrl").isNull()).isTrue();
        assertThat(refreshed.get("sealUnavailable").asBoolean()).isFalse();
        jdbc.update("UPDATE contract_template_version SET status='RETIRED' WHERE id=39791");
        jdbc.update("UPDATE contract_template_version SET status='ACTIVE' WHERE id=39753");
        org.mockito.Mockito.clearInvocations(archive);
        // 模拟上传期间俱乐部被明确停用。归档完成后必须重新锁定复核并在事务结束后补偿。
        org.mockito.Mockito.doAnswer(call -> {
            var files = call.callRealMethod();
            jdbc.update("UPDATE credit_account SET status='CLOSED' WHERE id=39752");
            return files;
        }).doCallRealMethod().when(archive).store(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong(),
                any(), any(), any(), any());
        post(409, ORDERS, submission, token, ORDER_KEY);
        verify(archive).discard(any(), any());
        assertNoCommittedOrder();
        assertThat(cartQuantity()).isEqualTo(3);
        jdbc.update("UPDATE credit_account SET status='ACTIVE' WHERE id=39752");
        org.mockito.Mockito.clearInvocations(files);
        var created = post(201, ORDERS, submission, token, ORDER_KEY);
        assertThat(created.get("defaultWarehouseCodes").isEmpty()).isTrue();
        assertThat(created.get("displayStatus").asString()).isEqualTo("PENDING_OUTBOUND");
        assertThat(created.get("paymentStatus").asString()).isEqualTo("UNPAID");
        assertThat(created.get("settlementAuthorizationStatus").asString()).isEqualTo("RELEASED");
        assertThat(created.get("nextAction").asString()).isEqualTo("VIEW_ORDER");
        assertThat(created.at("/orderStatus").asString()).isEqualTo("PENDING_OUTBOUND");
        assertThat(resultFor(token, ORDER_KEY, 200)).isEqualTo(created);
        resultFor(issueMiniToken(39702L), ORDER_KEY, 404);
        var changed = new LinkedHashMap<>(submission);
        changed.put("creditSignature", Map.of("agreementDigest", digest, "signaturePngBase64", "changed"));
        post(409, ORDERS, changed, token, ORDER_KEY);
        assertThat(created.at("/paymentDeadlineAt").isNull()).isTrue();
        assertThat(post(200, ORDERS, submission, token, ORDER_KEY)).isEqualTo(created);
        assertThat(post(409, renew, request, token, null).get("detail").asString()).contains("已提交");
        var confirmedClub = new LinkedHashMap<>(submission);
        confirmedClub.put("clubId", "39710");
        jdbc.update("UPDATE customer_club_purchase_role SET status='REVOKED', revoked_at=UTC_TIMESTAMP(6) WHERE id=39711");
        assertThat(post(200, ORDERS, confirmedClub, token, ORDER_KEY)).isEqualTo(created);
        assertThat(post(200, ORDERS, submission, token, ORDER_KEY)).isEqualTo(created);
        assertThat(get(200, subjects, token).get("items").isEmpty()).isTrue();
        post(403, ORDERS + "/quote", checkout, token, null);
        post(409, ORDERS, submission, token, "qa-credit-new-key");

        String orderNo = created.get("orderNo").asString();
        // 重复提交不再上传或创建履约记录。
        verify(files, times(2)).upload(any(), any());
        assertThat(jdbc.queryForObject("SELECT default_warehouse_code FROM trade_order_item WHERE order_no=?",
                String.class, orderNo)).isNull();
        assertThat(count("SELECT COUNT(*) FROM supply_fulfillment_task")).isZero();
        long orderId = jdbc.queryForObject("SELECT id FROM trade_order WHERE order_no=?", Long.class, orderNo);
        assertThat(orderNo).isEqualTo("DD" + orderId);
        var sections = quote.at("/contractPreview/sections");
        String info = sections.get("signingInfo").asString();
        String terms = sections.get("terms").asString();
        String details = sections.get("transactionDetails").asString();
        assertThat(info).contains("验收台球俱乐部", "签约供货方", "订单编号 " + orderNo, "到期日");
        assertThat(terms).contains("提前 30 天").doesNotContain("签约信息", "本单成交明细", "{{");
        assertThat(details).contains("QA-CREDIT-SKU", "应付");
        assertThat(quote.at("/contractPreview/content").asString())
                .isEqualTo("签约信息\n" + info + "\n\n合同条款\n" + terms + "\n\n本单成交明细\n" + details);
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
                WHERE a.signer_user_no=o.user_no AND t.id=39753 AND a.status='SIGNED' AND a.signed_at<=o.created_at
                  AND a.signed_snapshot->>'$.settlement_basis'='RECEIVABLE_ONLY'
                  AND JSON_CONTAINS_PATH(a.signed_snapshot, 'one', '$.credit_limit')=0
                  AND a.signature_image->>'$.file_key' LIKE '%.png' AND a.signed_pdf->>'$.file_key' LIKE '%.pdf'
                  AND LENGTH(a.signed_snapshot->>'$.document_sha256')=64 AND a.signed_snapshot->>'$.approval_hash'=v.approval_token_hash
                """)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM credit_reservation")).isZero();
        assertThat(count("SELECT COUNT(*) FROM credit_movement")).isZero();
        assertThat(count("SELECT COUNT(*) FROM contract_order_agreement")).isEqualTo(1);
        assertThat(usedCredit()).isEqualByComparingTo("10.00");
        assertThat(cartQuantity()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT order_no FROM trade_club_order_verification WHERE order_no=?", String.class, orderNo))
                .isEqualTo(orderNo);
        assertThat(jdbc.queryForObject("SELECT status FROM contract_order_agreement WHERE order_no=?", String.class, orderNo))
                .isEqualTo("SIGNED");
        verifySignedContractRequired(orderNo, orderId, quoteToken);
        // 旧合同可能只有模板引用。原版即使有章，也不能将模板图片当作客户签约时留存的章。
        assertThat(templates.agreement(orderNo).sealFileKey()).isEqualTo(sealKey);
        // 旧签署快照和边界损坏的快照均按原文显示，不能从标题猜分区，也不影响原件引用。
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            assertThat(jdbc.update("""
                    UPDATE contract_order_agreement SET signed_snapshot=JSON_SET(signed_snapshot,'$.details_start',1)
                    WHERE order_no=?
                    """, orderNo)).isOne();
            assertThat(ContractSections.from(templates.agreement(orderNo))).isNull();
            assertThat(jdbc.update("""
                    UPDATE contract_order_agreement SET signed_snapshot=JSON_REMOVE(signed_snapshot,'$.terms_start','$.details_start')
                    WHERE order_no=?
                    """, orderNo)).isOne();
            var legacy = templates.agreement(orderNo);
            assertThat(legacy.signedSnapshot()).isTrue();
            assertThat(ContractSections.from(legacy)).isNull();
            assertThat(legacy.content()).isEqualTo(quote.at("/contractPreview/content").asString());
            assertThat(legacy.sealFileKey()).isEqualTo(sealKey);
        });
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            assertThat(jdbc.update("""
                    UPDATE contract_order_agreement SET signed_snapshot=NULL,signed_seal_image=NULL
                    WHERE order_no=?
                    """, orderNo)).isOne();
            var historical = templates.agreement(orderNo);
            assertThat(historical.signedSnapshot()).isFalse();
            assertThat(historical.termsStart()).isNull();
            assertThat(historical.detailsStart()).isNull();
            assertThat(ContractSections.from(historical)).isNull();
            assertThat(historical.content()).isNotBlank();
            assertThat(historical.sealFileKey()).isNull();
        });
        assertThat(jdbc.queryForObject("SELECT signed_seal_image->>'$.file_key' FROM contract_order_agreement WHERE order_no=?",
                String.class, orderNo)).isEqualTo(sealKey);
        jdbc.update("UPDATE contract_template_version SET seller_name='后续供货方',title='修改后的标题',content_html='已改正文',seal_image=NULL,status='RETIRED' WHERE id=39753");
        var evidence = json.readTree(jdbc.queryForObject("SELECT signed_snapshot FROM contract_order_agreement WHERE order_no=?", String.class, orderNo));
        var verifyReceipt = java.security.Signature.getInstance("Ed25519");
        verifyReceipt.initVerify(KEYS.getPublic());
        var bytes = evidence.get("receipt_message").asString().getBytes(StandardCharsets.UTF_8);
        verifyReceipt.update(bytes);
        var proof = Base64.getDecoder().decode(evidence.get("receipt_signature").asString());
        assertThat(verifyReceipt.verify(proof)).isTrue();
        bytes[0]++;
        verifyReceipt.update(bytes);
        assertThat(verifyReceipt.verify(proof)).isFalse();
        post(403, renew, request, token, null);
        var signedContract = get(200, ORDERS + "/" + orderNo + "/contract", token);
        assertThat(signedContract.path("content")).isEqualTo(quote.at("/contractPreview/content"));
        assertThat(signedContract.path("sections")).isEqualTo(sections);
        assertThat(signedContract.path("title").asString()).isEqualTo("验收账期合同");
        assertThat(signedContract.path("content").asString()).contains(orderNo, "验收台球俱乐部", "签约供货方", "测试采购员", "QA-CREDIT-SKU");
        get(404, ORDERS + "/" + orderNo + "/contract", issueMiniToken(39702L));
        assertThat(signedContract.has("signatureUrl")).isFalse();
        assertThat(signedContract.path("hasSignature").asBoolean()).isTrue();
        assertThat(signedContract.has("occupiedAmount")).isFalse();
        assertThat(signedContract.path("content").asString()).doesNotContain("额度上限", "归属部门", "已用金额");
        String signaturePath = ORDERS + "/" + orderNo + "/contract?includeSignature=true";
        get(404, signaturePath, issueMiniToken(39702L));
        var handwriting = get(200, signaturePath, token);
        assertThat(handwriting.path("signatureUrl").asString())
                .isEqualTo("https://files.invalid/archive/" + evidence.get("signature_sha256").asString());
        assertThat(handwriting.toString()).doesNotContain("signatureFileKey", "signatureDigest", "signature.png");
        assertThat(signedContract.path("sealUrl").asString()).isEqualTo("https://files.invalid/order-seal");
        assertThat(signedContract.has("sealFileKey")).isFalse();
        org.mockito.Mockito.doReturn("https://files.invalid/same-order", "https://files.invalid/order-seal")
                .when(storage).signPrivateGet(sealKey);
        var reloaded = get(200, ORDERS + "/" + orderNo + "/contract", token);
        assertThat(reloaded.path("sealUrl").asString()).isEqualTo("https://files.invalid/same-order");
        assertThat(reloaded.path("content")).isEqualTo(signedContract.path("content"));
        var staff = post(200, "/api/admin/v1/auth/login", Map.of("username", "qa-credit-checkout", "password", PASSWORD),
                null, null).path("accessToken").asString();
        String adminPath = "/api/admin/v1/trade/orders/" + orderNo;
        var recorded = get(200, adminPath + "/contract", staff);
        org.mockito.Mockito.doThrow(new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "测试签发失败"))
                .doThrow(new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "测试签发失败"))
                .doReturn("https://files.invalid/order-seal").when(storage).signPrivateGet(sealKey);
        for (var failed : List.of(get(200, adminPath + "/contract", staff), get(200, ORDERS + "/" + orderNo + "/contract", token))) {
            assertThat(failed.path("sealUnavailable").asBoolean()).isTrue();
            assertThat(failed.path("sealUrl").isNull()).isTrue();
            assertThat(failed.path("contractNo")).isEqualTo(recorded.path("contractNo"));
        }
        assertThat(get(200, adminPath + "/contract", staff).path("sealUnavailable").asBoolean()).isFalse();
        assertThat(recorded.path("sections")).isEqualTo(sections);
        assertThat(recorded.path("content")).isEqualTo(signedContract.path("content"));
        assertThat(recorded.path("hasSignature").asBoolean()).isTrue();
        assertThat(recorded.path("sealUrl").asString()).isEqualTo("https://files.invalid/order-seal");
        assertThat(recorded.path("signatureUrl").asString()).isEqualTo("https://files.invalid/archive/" + evidence.get("signature_sha256").asString());
        assertThat(recorded.at("/contractFile/url").asString()).isEqualTo("https://files.invalid/archive/" + evidence.get("document_sha256").asString());
        assertThat(signedContract.path("partyAName").asString()).isEqualTo("验收台球俱乐部");
        assertThat(signedContract.path("partyBName").asString()).isEqualTo("签约供货方");
        assertThat(signedContract.path("signerName").asString()).isEqualTo("测试采购员");
        assertThat(signedContract.has("creditLimit")).isFalse();
        assertThat(recorded.has("creditLimit")).isFalse();
        assertThat(recorded.path("amount")).isEqualTo(signedContract.path("amount"));
        assertThat(recorded.path("effectiveAt")).isEqualTo(signedContract.path("effectiveAt"));
        assertThat(recorded.path("partyAName").asString()).isEqualTo("验收台球俱乐部");
        assertThat(recorded.path("partyBName").asString()).isEqualTo("签约供货方");
        assertThat(recorded.path("signerName").asString()).isEqualTo("测试采购员");
        assertThat(recorded.toString()).doesNotContain("signatureFileKey", "signatureDigest", "signature.png");
        var signedOwner = new FileStorage.Owner("contract_signed", orderId);
        var stored = archivedFiles.remove(signedOwner);
        var missingPersonal = get(200, signaturePath, token);
        assertThat(missingPersonal.path("hasSignature").asBoolean()).isFalse();
        assertThat(missingPersonal.has("signatureUrl")).isFalse();
        var missing = get(200, adminPath + "/contract", staff);
        var reference = get(200, adminPath + "/contract/template-reference", staff);
        assertThat(reference.size()).isEqualTo(2);
        assertThat(reference.path("orderNo").asString()).isEqualTo(orderNo);
        assertThat(reference.path("templateCode").asString()).isNotBlank()
                .isEqualTo(recorded.path("templateCode").asString());
        assertThat(missing.path("hasSignature").asBoolean()).isFalse();
        assertThat(missing.path("signatureUrl").isNull()).isTrue();
        assertThat(missing.path("status").asString()).isEqualTo("SIGNED");
        archivedFiles.put(signedOwner, stored);
        var createdAt = jdbc.queryForObject("SELECT created_at FROM trade_order WHERE id=?", LocalDateTime.class, orderId);
        var dueDate = jdbc.queryForObject("SELECT due_date FROM contract_order_agreement WHERE order_no=?", LocalDate.class, orderNo);
        assertThat(dueDate).isEqualTo(createdAt.atOffset(ZoneOffset.UTC)
                .atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDate().plusDays(30));
        String owner = issueMiniToken(39702L);
        assertThat(get(200, ORDERS, owner).get("total").asLong()).isZero();
        String managed = ORDERS + "?managed=true&clubCode=QA-CREDIT-CLUB";
        String own = ORDERS + "?clubCode=QA-CREDIT-CLUB";
        String card = ORDERS + "/credit-summary?clubCode=QA-CREDIT-CLUB";
        assertThat(get(200, own, token).get("total").asLong()).isOne();
        assertThat(get(200, own + "&settlementMode=CREDIT&paymentStatus=UNPAID", token).get("total").asLong()).isOne();
        assertThat(get(200, own, owner).get("total").asLong()).isZero();
        assertThat(get(200, ORDERS + "?clubCode=QA-OTHER", token).get("total").asLong()).isZero();
        assertThat(get(200, card, token).get("unpaidCount").asLong()).isOne();
        assertThat(get(200, card, owner).get("unpaidCount").asLong()).isZero();
        assertThat(get(200, card + "&managed=true", owner).get("unpaidCount").asLong()).isOne();
        get(403, card + "&managed=true", token);
        get(400, ORDERS + "/credit-summary?clubCode=", token);
        var creditSummary = get(200, managed + "&settlementMode=CREDIT&paymentStatus=UNPAID", owner).at("/items/0");
        assertThat(creditSummary.get("orderNo").asString()).isEqualTo(orderNo);
        assertThat(creditSummary.get("termCode").asString()).isEqualTo("ZQ39751");
        assertThat(creditSummary.get("creditDays").asInt()).isEqualTo(30);
        assertThat(creditSummary.get("creditReleased").asBoolean()).isTrue();
        assertThat(new BigDecimal(creditSummary.get("outstandingAmount").asString())).isEqualByComparingTo("40.00");
        assertThat(creditSummary.get("settledAt").isNull()).isTrue();
        assertThat(creditSummary.path("previewItems").size()).isOne();
        assertThat(creditSummary.at("/previewItems/0/skuCode").asString()).isEqualTo("QA-CREDIT-SKU");
        assertThat(new BigDecimal(creditSummary.path("receivedAmount").asString())).isZero();
        assertThat(new BigDecimal(creditSummary.path("adjustedAmount").asString())).isZero();
        jdbc.update("UPDATE finance_receivable SET adjusted_amount=16 WHERE order_no=?", orderNo);
        var reduced = get(200, own, token).at("/items/0");
        assertThat(new BigDecimal(reduced.get("receivedAmount").asString())).isZero();
        assertThat(new BigDecimal(reduced.get("adjustedAmount").asString())).isEqualByComparingTo("16");
        assertThat(new BigDecimal(reduced.get("outstandingAmount").asString())).isEqualByComparingTo("24");
        jdbc.update("UPDATE finance_receivable SET adjusted_amount=0 WHERE order_no=?", orderNo);
        assertThat(creditSummary.get("remindDays").asInt()).isEqualTo(30);
        assertThat(creditSummary.get("remindDate").asString()).isEqualTo(dueDate.minusDays(30).toString());
        assertThat(creditSummary.get("reminderDue").asBoolean()).isTrue();
        assertThat(creditSummary.get("creditReminderStatus").asString()).isEqualTo("DUE_SOON");
        assertThat(creditSummary.get("creditDueInDays").asInt()).isEqualTo(30);
        var totals = get(200, card + "&managed=true", owner);
        assertThat(totals.get("dueSoonCount").asInt()).isOne();
        assertThat(totals.get("dueTodayCount").asInt()).isZero();
        assertThat(totals.get("overdueCount").asInt()).isZero();
        assertThat(get(200, card, owner).get("dueSoonCount").asInt()).isZero();
        for (int wrong : List.of(39, 41)) {
            jdbc.update("UPDATE finance_receivable SET receivable_amount=? WHERE order_no=?", wrong, orderNo);
            var inconsistent = get(200, managed, owner).at("/items/0");
            assertThat(inconsistent.get("outstandingAmount").isNull()).isTrue();
            assertThat(inconsistent.get("reminderDue").asBoolean()).isFalse();
            assertThat(inconsistent.get("remindDate").isNull()).isTrue();
            assertThat(inconsistent.get("creditReminderStatus").isNull()).isTrue();
            assertThat(get(200, card, token).get("dueSoonCount").asInt()).isZero();
            assertThat(get(200, ORDERS + "/" + orderNo, owner).get("order")).isEqualTo(inconsistent);
        }
        jdbc.update("UPDATE finance_receivable SET receivable_amount=40 WHERE order_no=?", orderNo);
        // 模拟遗留记录缺少已签合同。原始欠款及到期日保留，不能触发会员催收。
        jdbc.update("UPDATE contract_order_agreement SET deleted=1 WHERE order_no=?", orderNo);
        var unverified = get(200, managed, owner).at("/items/0");
        assertThat(unverified.get("reminderDue").asBoolean()).isFalse();
        assertThat(unverified.get("remindDate").isNull()).isTrue();
        assertThat(unverified.get("dueDate")).isEqualTo(creditSummary.get("dueDate"));
        assertThat(unverified.get("outstandingAmount")).isEqualTo(creditSummary.get("outstandingAmount"));
        assertThat(get(200, ORDERS + "/" + orderNo, owner).get("order")).isEqualTo(unverified);
        jdbc.update("UPDATE contract_order_agreement SET deleted=0 WHERE order_no=?", orderNo);
        assertThat(creditSummary.get("pricingVersion").asInt()).isEqualTo(1);
        assertThat(creditSummary.get("discountSource").asString()).isEqualTo("NONE");
        jdbc.update("UPDATE credit_risk_policy SET warn_before_days=0 WHERE policy_version='ORDER-WARNING'");
        var revised = get(200, managed, owner).at("/items/0");
        assertThat(revised.get("reminderDue").asBoolean()).isFalse();
        assertThat(revised.get("creditDueInDays").isNull()).isTrue();
        assertThat(get(200, card, token).get("dueSoonCount").asInt()).isZero();
        assertThat(revised.get("remindDate").isNull()).isTrue();
        assertThat(revised.get("remindDays").asInt()).isZero();
        assertThat(revised.get("dueDate")).isEqualTo(creditSummary.get("dueDate"));
        // 仅推进只读业务日，同一笔签约订单、应收与冻结到期日不变。
        try {
            org.mockito.Mockito.doReturn(dueDate).when(reminderCalendar).today();
            assertThat(get(200, card, token).get("dueTodayCount").asInt()).isOne();
            var dueToday = get(200, managed, owner).at("/items/0");
            assertThat(dueToday.get("creditReminderStatus").asString()).isEqualTo("DUE_TODAY");
            assertThat(dueToday.get("reminderDue").asBoolean()).isFalse();
            assertThat(dueToday.get("remindDate").isNull()).isTrue();
            reminders.scan();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_repayment_reminder WHERE order_no=?",
                    Integer.class, orderNo)).isZero();
            org.mockito.Mockito.doReturn(dueDate.plusDays(1)).when(reminderCalendar).today();
            var overdue = get(200, ORDERS + "/" + orderNo, token).get("order");
            assertThat(overdue.get("creditReminderStatus").asString()).isEqualTo("OVERDUE");
            assertThat(overdue.get("reminderDue").asBoolean()).isFalse();
            assertThat(get(200, card, token).get("overdueCount").asInt()).isOne();
            var policy = paymentTerms.checkoutPolicy(false);
            org.mockito.Mockito.doReturn(new com.rigour.mall.credit.api.PaymentTerms.CheckoutPolicy(
                    policy.cashRate(), 3)).when(paymentTerms).checkoutPolicy(false);
            for (int days : List.of(4, 3, 2, 1, 0, -1, -30)) {
                org.mockito.Mockito.doReturn(dueDate.minusDays(days)).when(reminderCalendar).today();
                var item = get(200, managed, owner).at("/items/0");
                var detail = get(200, ORDERS + "/" + orderNo, token).get("order");
                var summary = get(200, card, token);
                assertThat(item.get("creditReminderStatus")).isEqualTo(detail.get("creditReminderStatus"));
                assertThat(item.get("creditDueInDays")).isEqualTo(detail.get("creditDueInDays"));
                assertThat(item.get("reminderDue").asBoolean()).isEqualTo(days >= 0 && days <= 3);
                if (days > 3) {
                    assertThat(item.get("creditReminderStatus").isNull()).isTrue();
                    assertThat(item.get("creditDueInDays").isNull()).isTrue();
                } else {
                    assertThat(item.get("creditReminderStatus").asString())
                            .isEqualTo(days > 0 ? "DUE_SOON" : days == 0 ? "DUE_TODAY" : "OVERDUE");
                    assertThat(item.get("creditDueInDays").asInt()).isEqualTo(days);
                }
                assertThat(summary.get("dueSoonCount").asInt()).isEqualTo(days > 0 && days <= 3 ? 1 : 0);
                assertThat(summary.get("dueTodayCount").asInt()).isEqualTo(days == 0 ? 1 : 0);
                assertThat(summary.get("overdueCount").asInt()).isEqualTo(days < 0 ? 1 : 0);
            }
        } finally {
            org.mockito.Mockito.reset(paymentTerms, reminderCalendar);
        }
        jdbc.update("UPDATE credit_risk_policy SET warn_before_days=30 WHERE policy_version='ORDER-WARNING'");
        assertThat(get(200, managed, owner).at("/items/0")).isEqualTo(creditSummary);
        get(403, managed, token);
        var managedDetail = get(200, ORDERS + "/" + orderNo, owner);
        assertThat(managedDetail.get("order")).isEqualTo(creditSummary);
        assertThat(managedDetail.at("/order/mine").asBoolean()).isFalse();
        assertThat(managedDetail.path("buyerNote").isNull() || !managedDetail.has("buyerNote")).isTrue();
        assertThat(managedDetail.path("address").isNull() || !managedDetail.has("address")).isTrue();
        assertThat(managedDetail.get("canCancel").asBoolean()).isFalse();
        jdbc.update("UPDATE customer_club_purchase_role SET deleted=1 WHERE id=39712");
        get(403, managed, owner);
        get(403, card + "&managed=true", owner);
        get(404, ORDERS + "/" + orderNo, owner);

        jdbc.update("UPDATE customer_club_purchase_role SET status='ACTIVE', revoked_at=NULL WHERE id=39711");
        verifyCreditRelease(orderNo, created.get("contractNo").asString(), token);
        verifyEachTermAndClubCash(token);
        assertThat(get(200, adminPath, staff).at("/payment/paidAt").isNull()).isTrue();
        verify(warehouse).getFulfillmentProgress(orderNo);
        verifyNoMoreInteractions(warehouse);
    }

    private OrderSubmissionDraft creditDraft(long id, LocalDateTime createdAt, String quoteHash) {
        var amount = new BigDecimal("40.00");
        var line = new OrderSubmissionItem(39741, 39721, 39731, OFFER, "QA-CREDIT-SPU", "QA-CREDIT-SKU",
                "测试止滑巧粉", "绿色单粒", "SINGLE", 2, 1, 2, new BigDecimal("20.00"), BigDecimal.ZERO,
                amount, "1.1.1.1", null, null, "件", "耗材", null);
        var address = new OrderSubmissionAddress(39713L, "验收", "13800000063", "410000", "410300", "410302", "测试");
        return new OrderSubmissionDraft(BUYER, "QA-CREDIT-BUYER", 39710L, "QA-CREDIT-CLUB", OrderSettlementMode.CREDIT,
                "b".repeat(64), "c".repeat(64), quoteHash, "ZQ39751", 30, null, amount, BigDecimal.ZERO,
                BigDecimal.ZERO, amount, createdAt, null, null, null, address, List.of(line), List.of(), null,
                null, "13800000061", id);
    }

    private void verifySignedContractRequired(String orderNo, long id, String quote) throws Exception {
        var createdAt = jdbc.queryForObject("SELECT created_at FROM trade_order WHERE order_no=?", LocalDateTime.class, orderNo);
        var hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(quote.getBytes(StandardCharsets.UTF_8)));
        var draft = creditDraft(id, createdAt, hash);
        tx.executeWithoutResult(status -> {
            assertThat(signatures.matches(orderNo, draft)).isTrue();
            assertThat(signatures.matches(orderNo, creditDraft(id, createdAt, "0".repeat(64)))).isFalse();
        });
        // 每次只改一项并回滚。已有同编号合同或 SIGNED 状态，仍须逐项核验签署事实。
        for (String change : List.of("contract_amount=39.99", "credit_days=29", "due_date=due_date + INTERVAL 1 DAY",
                "signer_user_no='QA-CREDIT-OWNER'", "club_code='QA-SECOND-CREDIT-CLUB'", "signed_pdf=NULL",
                "signature_image=NULL", "status='PENDING_SIGN'", "signed_at=signed_at + INTERVAL 1 DAY",
                "signed_snapshot=JSON_SET(signed_snapshot,'$.title','其他合同')",
                "signed_seal_image=JSON_OBJECT('file_key','unexpected/seal.png','url','')",
                "signed_snapshot=JSON_REMOVE(signed_snapshot,'$.settlement_basis')",
                "signed_snapshot=NULL", "signed_snapshot=JSON_SET(signed_snapshot,'$.receipt_signature','invalid')")) {
            tx.executeWithoutResult(status -> {
                status.setRollbackOnly();
                assertThat(jdbc.update("UPDATE contract_order_agreement SET " + change + " WHERE order_no=?", orderNo)).isOne();
                assertThat(signatures.matches(orderNo, draft)).as(change).isFalse();
            });
        }
    }

    private void verifyEachTermAndClubCash(String token) throws Exception {
        jdbc.update("UPDATE customer_club_purchase_role SET deleted=0 WHERE id=39712");
        jdbc.update("UPDATE supply_warehouse SET status='DISABLED' WHERE warehouse_code='QA-CREDIT-HQ'");
        jdbc.update("UPDATE catalog_spu SET unit_name='盒' WHERE id=39721");
        jdbc.update("UPDATE sys_dict_item SET item_label='小盒' WHERE dict_code='product_unit' AND item_code='盒'");
        jdbc.update("UPDATE sys_dict_item SET item_label='整箱' WHERE dict_code='product_aux_unit' AND item_code='箱'");
        jdbc.update("""
                UPDATE contract_template_version SET status='ACTIVE',
                  content_html='合同 {{合同编号}} 订单 {{订单编号}} 应付 {{应付金额}} 期限 {{账期天数}} 到期 {{账期到期日}}'
                WHERE id IN (39781,39782,39783)
                """);
        String checks = "/api/mini/v1/trade/order-approvals/";
        int attempts = 1;
        jdbc.update("""
                UPDATE customer_club SET province_code='410000',city_code='410300',district_code='410311',
                    detail_address='档案配送地址' WHERE id=39710
                """);
        var personal = post(201, "/api/mini/v1/addresses", Map.of("receiverName", "测试收货人",
                "receiverPhone", "13800000064", "provinceCode", "410000", "cityCode", "410300",
                "districtCode", "410311", "detailAddress", "本人配送地址"), token, null);
        var choices = get(200, "/api/mini/v1/trade/order-address-options", token).get("items");
        assertThat(choices.size()).isEqualTo(3);
        assertThat(choices.get(0).get("source").asString()).isEqualTo("CLUB_PROFILE");
        assertThat(choices.get(1).get("source").asString()).isEqualTo("CLUB");
        assertThat(choices.get(2).get("addressId")).isEqualTo(personal.get("addressId"));
        for (String code : List.of("COD", "NET15", "NET30", "CASH")) {
            boolean cash = code.equals("CASH");
            if ("NET15".equals(code)) {
                // 从单盒换成四盒一箱，保持每个销售单位的售价和授信占用不变。
                jdbc.update("UPDATE catalog_sku SET base_price=5.00,pieces_per_box=4,version=version+1 WHERE id=39731");
                jdbc.update("UPDATE catalog_listing SET sale_unit_mode='CASE',box_qty=4,case_pack_qty=4,version=version+1 WHERE id=39741");
            }
            var order = new LinkedHashMap<String,Object>();
            // 三种地址都经过预结算和正式提交，只有账期需要短信授权，个人地址不改变俱乐部采购身份。
            int index = cash || "NET30".equals(code) ? 2 : "COD".equals(code) ? 0 : 1;
            var selectedAddress = choices.get(index);
            order.put("addressId", selectedAddress.get("addressId").asString());
            order.put("clubId", "39710");
            order.put("settlementMode", cash ? "CASH" : "CREDIT");
            order.put("items", List.of(Map.of("offerId", OFFER, "skuCode", "QA-CREDIT-SKU", "quantity", 1)));
            if (!cash) order.put("termCode", code);
            else {
                jdbc.update("UPDATE credit_risk_policy SET cash_discount_enabled=1,cash_discount=7 WHERE policy_version='ORDER-WARNING'");
                org.mockito.Mockito.doReturn(false).when(archive).ready();
                var options = get(200, "/api/mini/v1/trade/order-credit-options?clubId=39710", token);
                assertThat(options.path("signingReady").asBoolean()).isFalse();
                assertThat(options.path("defaultTermCode").asString()).isEqualTo("CASH");
                assertThat(options.path("cashEnabled").asBoolean()).isTrue();
            }
            var quote = post(200, ORDERS + "/quote", order, token, null);
            assertThat(quote.get("approvalRequired").asBoolean()).isEqualTo(!cash);
            String quoteToken = quote.path("quoteToken").asString();
            assertThat(quote.get("settlementMode").asString()).isEqualTo(cash ? "CASH" : "CREDIT");
            if (!cash) assertThat(new BigDecimal(quote.get("discountRate").asString())).isEqualByComparingTo("1");
            if (cash) {
                post(400, checks + "send", Map.of("order", order, "quoteToken", quoteToken), token, null);
                post(400, checks + "verify", Map.of("order", order, "quoteToken", quoteToken,
                        "challengeNo", "a".repeat(32), "code", "000000"), token, null);
                verify(sms, times(attempts)).send(any(), any(), any(), org.mockito.ArgumentMatchers.anyInt());
                var stale = new LinkedHashMap<>(order);
                stale.put("quoteToken", quoteToken);
                stale.put("approvalToken", "stale-grant");
                post(400, ORDERS, stale, token, "stale-cash-approval");
                resultFor(token, "stale-cash-approval", 404);
            } else {
                var noApproval = new LinkedHashMap<>(order);
                noApproval.put("quoteToken", quoteToken);
                var denied = post(403, ORDERS, noApproval, token, "submit-" + code);
                assertThat(denied.path("code").asString()).isEqualTo("ORDER_APPROVAL_TOKEN_INVALID");
                resultFor(token, "submit-" + code, 404);
                var challenge = post(200, checks + "send", Map.of("order", order, "quoteToken", quoteToken), token, null);
                var message = ArgumentCaptor.forClass(String.class);
                verify(sms, times(++attempts)).send(any(), any(), message.capture(), org.mockito.ArgumentMatchers.anyInt());
                var grant = post(200, checks + "verify", Map.of("order", order, "quoteToken", quoteToken,
                        "challengeNo", challenge.get("challengeNo").asString(), "code", message.getValue()), token, null);
                assertThat(grant.get("expiresAt")).isEqualTo(challenge.get("expiresAt"));
                order.put("approvalToken", grant.get("approvalToken").asString());
                awaitVerificationTime(challenge.get("challengeNo").asString());
            }
            order.put("quoteToken", quoteToken);
            if (!cash) {
                assertThat(quote.at("/contractPreview/signable").asBoolean()).isTrue();
                boolean single = "COD".equals(code);
                assertThat(quote.at("/items/0/saleUnitName").asString()).isEqualTo(single ? "小盒" : "整箱");
                assertThat(quote.at("/items/0/baseUnitQuantity").asInt()).isEqualTo(single ? 1 : 4);
                assertThat(new BigDecimal(quote.get("payableAmount").asString())).isEqualByComparingTo("20.00");
                assertThat(quote.at("/contractPreview/content").asString())
                        .contains(single ? "¥20.00 × 1 小盒" : "¥20.00 × 1 整箱（每整箱 4 小盒）");
                order.put("creditSignature", Map.of("agreementDigest", quote.at("/contractPreview/agreementDigest").asString(),
                        "signaturePngBase64", testInk()));
            }
            var key = "submit-" + code;
            var result = post(201, ORDERS, order, token, key);
            assertThat(jdbc.queryForObject("""
                    SELECT a.detail_address FROM trade_order_address_snapshot a
                    JOIN trade_order o ON o.order_no=a.order_no WHERE o.order_no=? AND o.club_code='QA-CREDIT-CLUB'
                    """, String.class, result.get("orderNo").asString()))
                    .isEqualTo(selectedAddress.get("detailAddress").asString());
            assertThat(resultFor(token, key, 200)).isEqualTo(result);
            assertThat(result.get("nextAction").asString()).isEqualTo(cash ? "PAY" : "VIEW_ORDER");
            if (cash) {
                assertThat(result.get("contractNo").isNull()).isTrue();
                assertThat(post(200, ORDERS, order, token, key).get("orderNo")).isEqualTo(result.get("orderNo"));
                verifyClubCashPricing(token, result.get("orderNo").asString());
            } else {
                if ("NET30".equals(code)) {
                    // 已签合同必须保留原单位，不能跟随字典更名。
                    jdbc.update("UPDATE sys_dict_item SET item_label='盒' WHERE dict_code='product_unit' AND item_code='盒'");
                    jdbc.update("UPDATE sys_dict_item SET item_label='箱' WHERE dict_code='product_aux_unit' AND item_code='箱'");
                }
                var contract = get(200, ORDERS + "/" + result.get("orderNo").asString() + "/contract", token);
                assertThat(contract.get("status").asString()).isEqualTo("SIGNED");
                assertThat(contract.get("content")).isEqualTo(quote.at("/contractPreview/content"));
                assertThat(contract.get("dueDate")).isEqualTo(quote.at("/contractPreview/estimatedDueDate"));
                assertThat(contract.get("creditDays").asInt()).isEqualTo(Map.of("COD", 7, "NET15", 15, "NET30", 30).get(code));
            }
        }
        assertThat(usedCredit()).isEqualByComparingTo("10.00");
        verifyEarlyCollection(token);
        assertThat(count("SELECT COUNT(*) FROM contract_order_agreement WHERE status='SIGNED'")).isEqualTo(4);
        assertThat(count("SELECT COUNT(*) FROM trade_order WHERE status='PENDING_SIGN'")).isZero();
        assertThat(count("SELECT COUNT(*) FROM finance_receivable WHERE status='OPEN' AND received_amount=0")).isEqualTo(4);
        assertThat(cartQuantity()).isEqualTo(1);
        verifyChannelRepayment(token);
        verifyClubCashCancellation(token, resultFor(token, "submit-CASH", 200).get("orderNo").asString());
    }

    /** 复用真实现金免短信报价和下单链路。付款检查只取本地锁，不调用渠道。 */
    private void verifyClubCashPricing(String buyer, String no) throws Exception {
        var login = post(200, "/api/admin/v1/auth/login", Map.of("username", "qa-credit-checkout", "password", PASSWORD), null, null);
        String staff = login.get("accessToken").asString();
        String path = "/api/admin/v1/trade/orders/" + no;
        String change = path + "/price-adjustments";
        jdbc.update("""
                INSERT INTO catalog_cash_discount_rule
                    (id,rule_code,name,province_codes_json,city_codes_json,min_order_amount,
                     sales_min_rate_bps,sales_max_rate_bps,valid_from,valid_to,enabled)
                VALUES (39899,'CD39899','现金调价',JSON_ARRAY('410000'),JSON_ARRAY('410300'),20,5000,8000,
                        UTC_TIMESTAMP(6) - INTERVAL 1 DAY,UTC_TIMESTAMP(6) + INTERVAL 1 DAY,1)
                """);
        assertThat(jdbc.queryForObject("SELECT initial_club_cash_amount FROM trade_order_submission WHERE order_no=?",
                BigDecimal.class, no)).isEqualByComparingTo("14.00");
        assertThat(count("SELECT COUNT(*) FROM trade_order_submission WHERE initial_club_cash_amount IS NOT NULL")).isOne();
        var detail = get(200, path, staff);
        assertThat(detail.at("/order/allowedActions").valueStream().map(JsonNode::asString))
                .contains("SET_SALES_DISCOUNT").doesNotContain("DELETE_ORDER");
        assertThat(detail.at("/salesDiscount/options").valueStream().map(row -> row.get("rateBps").asInt()))
                .hasSize(20).contains(5000, 6000, 6900).doesNotContain(7000, 8000);
        var delete = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path + "?version=1"))
                .header("Authorization", "Bearer " + staff).header("Idempotency-Key", "club-delete").DELETE().build();
        assertThat(http.send(delete, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(409);

        var apply = salesRate(1, 6000);
        for (int rate : List.of(7000, 8000, 4900)) {
            post(409, change, salesRate(1, rate), staff, "blocked-" + rate);
        }
        jdbc.update("UPDATE trade_order_submission SET initial_club_cash_amount=NULL WHERE order_no=?", no);
        assertThat(get(200, path, staff).at("/salesDiscount/eligible").asBoolean()).isFalse();
        post(409, change, apply, staff, "old-club");
        // 在隔离库中复现早期无上限、旧版短信带上限和冲突来源，均不依赖当前发码。
        jdbc.update("""
                INSERT INTO trade_club_order_verification
                    (id,order_no,club_code,target_phone,challenge_no,code_hash,status,verified_at,expires_at,
                     buyer_no,checkout_token_hash,approval_token_hash)
                VALUES (39898,?,'QA-CREDIT-CLUB',?,REPEAT('b',32),'test','VERIFIED',
                        UTC_TIMESTAMP(6) - INTERVAL 1 DAY,UTC_TIMESTAMP(6) - INTERVAL 23 HOUR,
                        'QA-CREDIT-BUYER',REPEAT('b',64),REPEAT('c',64))
                """, no, OWNER_PHONE);
        post(409, change, apply, staff, "old-no-limit");
        jdbc.update("UPDATE trade_club_order_verification SET approved_cash_amount=14 WHERE id=39898");
        assertThat(get(200, path, staff).at("/salesDiscount/eligible").asBoolean()).isTrue();
        jdbc.update("UPDATE trade_order_submission SET initial_club_cash_amount=14 WHERE order_no=?", no);
        post(409, change, apply, staff, "two-limits");
        jdbc.update("DELETE FROM trade_club_order_verification WHERE id=39898");
        jdbc.update("UPDATE trade_order_submission SET initial_club_cash_amount=15 WHERE order_no=?", no);
        post(409, change, apply, staff, "bad-initial-price");
        jdbc.update("UPDATE trade_order_submission SET initial_club_cash_amount=14 WHERE order_no=?", no);
        jdbc.update("UPDATE finance_receivable SET deleted=1 WHERE order_no=?", no);
        post(409, change, apply, staff, "no-bill");
        jdbc.update("UPDATE finance_receivable SET deleted=0,receivable_amount=13 WHERE order_no=?", no);
        post(409, change, apply, staff, "wrong-bill");
        jdbc.update("UPDATE finance_receivable SET receivable_amount=14 WHERE order_no=?", no);
        jdbc.update("UPDATE catalog_cash_discount_rule SET min_order_amount=20.01 WHERE id=39899");
        post(409, change, apply, staff, "min-goods");
        jdbc.update("UPDATE catalog_cash_discount_rule SET min_order_amount=20,city_codes_json=JSON_ARRAY('410100') WHERE id=39899");
        post(409, change, apply, staff, "wrong-city");
        jdbc.update("UPDATE catalog_cash_discount_rule SET city_codes_json=JSON_ARRAY('410300') WHERE id=39899");
        assertCashPrice(no, buyer, 1, 14);
        // 明细和订单已更新后模拟应收乐观锁冲突，回滚后可以用原键重试。
        tx.executeWithoutResult(ignored -> org.mockito.Mockito.doThrow(com.rigour.mall.finance.api.FinanceError.RECEIVABLE_CHANGED.exception())
                .doCallRealMethod().when(cashBills).reprice(org.mockito.ArgumentMatchers.eq(no), any(), any(), any(),
                        org.mockito.ArgumentMatchers.anyLong()));
        post(409, change, apply, staff, "club-price");
        assertCashPrice(no, buyer, 1, 14);
        var adjusted = post(200, change, apply, staff, "club-price");
        assertThat(post(200, change, apply, staff, "club-price")).isEqualTo(adjusted);
        assertThat(adjusted.get("discountSource").asString()).isEqualTo("SALES_OVERRIDE");
        assertCashPrice(no, buyer, 2, 12);
        assertThat(resultFor(buyer, "submit-CASH", 200).get("orderNo").asString()).isEqualTo(no);
        post(409, change, apply, staff, "old-version");
        post(409, change, salesRate(2, 6500), staff, "below-limit-but-higher");
        post(409, change, salesRate(2, 6000), staff, "same-amount");
        var parallel = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + change))
                .header("Authorization", "Bearer " + staff).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(salesRate(2, 5000))));
        var first = http.sendAsync(parallel.setHeader("Idempotency-Key", "lower-first").build(),
                HttpResponse.BodyHandlers.discarding());
        var second = http.sendAsync(parallel.setHeader("Idempotency-Key", "lower-second").build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(List.of(first.join().statusCode(), second.join().statusCode())).containsExactlyInAnyOrder(200, 409);
        assertCashPrice(no, buyer, 3, 10);
        var restore = Map.of("version", 3, "action", "RESTORE");
        var lowest = get(200, path, staff).get("salesDiscount");
        assertThat(lowest.get("eligible").asBoolean()).isFalse();
        assertThat(lowest.get("canRestore").asBoolean()).isTrue();
        assertThat(lowest.get("reason").asString()).contains("可恢复至首次确认金额");
        assertThat(lowest.get("originalPayableAmount").asInt()).isEqualTo(14);
        jdbc.update("UPDATE catalog_cash_discount_rule SET enabled=0 WHERE id=39899");
        post(409, change, restore, staff, "no-rule");
        jdbc.update("UPDATE catalog_cash_discount_rule SET enabled=1,valid_to=UTC_TIMESTAMP(6) - INTERVAL 1 HOUR WHERE id=39899");
        post(409, change, restore, staff, "expired-rule");
        jdbc.update("UPDATE catalog_cash_discount_rule SET valid_to=UTC_TIMESTAMP(6) + INTERVAL 1 DAY WHERE id=39899");
        jdbc.update("UPDATE trade_order_item SET shipped_qty=1 WHERE order_no=?", no);
        post(409, change, restore, staff, "shipped");
        jdbc.update("UPDATE trade_order_item SET shipped_qty=0 WHERE order_no=?", no);
        for (String status : List.of("FAILED", "CLOSED", "PENDING")) {
            jdbc.update("""
                    INSERT INTO finance_payment_txn (id,txn_no,order_no,channel,amount,status,price_version_no)
                    VALUES (39898,'ZF39898',?,'WECHAT',10,?,3)
                    """, no, status);
            post(409, change, restore, staff, "started-" + status);
            jdbc.update("DELETE FROM finance_payment_txn WHERE id=39898");
        }
        jdbc.update("UPDATE credit_risk_policy SET cash_discount_enabled=0 WHERE policy_version='ORDER-WARNING'");
        post(200, change, restore, staff, "restore-club");
        assertCashPrice(no, buyer, 4, 14);
        assertThat(get(200, path, staff).at("/salesDiscount/history").size()).isEqualTo(3);
        verify(warehouse, times(5)).getFulfillmentProgress(no);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_club_order_verification WHERE order_no=?",
                Long.class, no)).isZero();
    }

    private Map<String, Object> salesRate(int version, int rate) {
        return Map.of("version", version, "action", "APPLY", "ruleId", "39899", "rateBps", rate);
    }

    private void assertCashPrice(String no, String buyer, int version, int expected) throws Exception {
        var detail = get(200, ORDERS + "/" + no, buyer).get("order");
        assertThat(detail.get("pricingVersion").asInt()).isEqualTo(version);
        assertThat(detail.get("payableAmount").asInt()).isEqualTo(expected);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order o
                JOIN finance_receivable r ON r.order_no=o.order_no AND r.deleted=0
                JOIN trade_order_price_version p ON p.order_no=o.order_no AND p.is_active=1
                WHERE o.order_no=? AND o.payable_amount=? AND o.current_price_version_no=?
                  AND o.payable_amount=p.adjusted_amount AND p.version_no=o.current_price_version_no
                  AND r.receivable_amount=o.payable_amount AND r.received_amount=0 AND r.status='OPEN'
                  AND o.payable_amount=(SELECT SUM(line_payable_amount) FROM trade_order_item WHERE order_no=o.order_no)
                  AND o.discount_amount=(SELECT SUM(line_discount_amount) FROM trade_order_item WHERE order_no=o.order_no)
                """, Long.class, no, expected, version)).isOne();
        var attempt = new TransactionTemplate(tx.getTransactionManager());
        attempt.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
        if (version > 1) {
            assertThatThrownBy(() -> attempt.execute(s -> cashPayments.lockPayable(BUYER, no, 1)))
                    .isInstanceOf(BizException.class);
        }
        var current = attempt.execute(s -> cashPayments.lockPayable(BUYER, no, version));
        assertThat(current.amountFen()).isEqualTo(expected * 100L);
    }

    /** 保留下单首价，不能阻塞下单人撤销未付款现金单，也不能让负责人代为撤单。 */
    private void verifyClubCashCancellation(String buyer, String no) throws Exception {
        String path = ORDERS + "/" + no;
        String owner = issueMiniToken(39702L);
        var before = get(200, path, buyer);
        assertThat(before.get("canCancel").asBoolean()).isTrue();
        assertThat(get(200, path, owner).get("canCancel").asBoolean()).isFalse();
        var cancel = path + "/cancel?version=" + before.at("/order/version").asLong();
        post(404, cancel, Map.of(), owner, "other-cancel");
        var balance = usedCredit();
        for (int i = 0; i < 2; i++) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + cancel))
                    .timeout(Duration.ofSeconds(20)).header("Authorization", "Bearer " + buyer)
                    .header("Idempotency-Key", "buyer-cancel").POST(HttpRequest.BodyPublishers.noBody()).build();
            assertThat(http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(204);
        }
        for (String token : List.of(buyer, owner)) {
            var after = get(200, path, token);
            assertThat(after.at("/order/paymentStatus").asString()).isEqualTo("CANCELED");
            assertThat(after.get("canCancel").asBoolean()).isFalse();
        }
        assertThat(usedCredit()).isEqualByComparingTo(balance);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM finance_receivable WHERE order_no=? AND deleted=1
                 AND status='CLOSED' AND received_amount=0
                """, Long.class, no)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_club_order_verification WHERE order_no=?",
                Long.class, no)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order_status_log WHERE order_no=? AND to_status='CANCELLED'",
                Long.class, no)).isOne();
    }

    /** 复用本人签约的 15 天订单。模拟消息服务和微信流水，财务仍由有权用户确认到账。 */
    private void verifyChannelRepayment(String token) throws Exception {
        String no = jdbc.queryForObject("SELECT order_no FROM trade_order WHERE credit_term_code='NET15' AND status='TO_SHIP'",
                String.class);
        String ar = jdbc.queryForObject("SELECT receivable_no FROM finance_receivable WHERE order_no=?", String.class, no);
        var login = post(200, "/api/admin/v1/auth/login", Map.of("username", "qa-credit-checkout", "password", PASSWORD), null, null);
        String admin = login.get("accessToken").asString();
        String path = "/api/admin/v1/finance/receivables/" + ar;
        var version = get(200, path, admin).at("/account/version").asLong();
        var before = get(200, ORDERS + "/" + no, token).get("order");
        assertThat(before.get("mine").asBoolean()).isTrue();
        assertThat(before.get("reminderDue").asBoolean()).isTrue();
        var creditBefore = usedCredit();
        var cancel = ORDERS + "/" + no + "/cancel?version=" + before.get("version").asLong();
        for (int i = 0; i < 2; i++) {
            var denied = post(409, cancel, Map.of(), token, "cancel-signed-credit");
            assertThat(denied.get("reasonCode").asString()).isEqualTo("71000259");
            assertThat(denied.get("detail").asString()).isEqualTo("账期订单不支持直接取消，请联系平台处理");
        }
        var current = get(200, ORDERS + "/" + no, token);
        assertThat(current.get("canCancel").asBoolean()).isFalse();
        assertThat(current.at("/order/version")).isEqualTo(before.get("version"));
        assertThat(current.at("/order/outstandingAmount")).isEqualTo(before.get("outstandingAmount"));
        assertThat(get(200, path, admin).at("/account/version").asLong()).isEqualTo(version);
        assertThat(usedCredit()).isEqualByComparingTo(creditBefore);
        assertThat(new BigDecimal(before.get("outstandingAmount").asString())).isEqualByComparingTo("20");
        var receipt = new java.util.HashSet<String>();
        var channel = org.mockito.Mockito.mock(ReminderChannel.class);
        String key = no + "/" + before.get("dueDate").asString();
        when(channel.send(key)).thenReturn(false, true);
        String notices = "SELECT COUNT(*) FROM credit_repayment_reminder WHERE channel='MINI_INBOX' "
                + "AND status='SENT' AND sent_at IS NOT NULL AND order_no='" + no + "'";
        // 15 天档即使已在 30 天展示窗口内，也不能补发过去的提前节点。
        reminders.scan();
        assertThat(count(notices)).isZero();
        jdbc.update("UPDATE credit_risk_policy SET warn_before_days=15 WHERE policy_version='ORDER-WARNING'");
        // 写入要求已有事务，设置失败分支时也须经同一事务代理。验证写入后抛错会整笔回滚。
        tx.executeWithoutResult(ignored -> org.mockito.Mockito.doAnswer(call -> {
            call.callRealMethod();
            throw new IllegalStateException("站内写入异常");
        }).doCallRealMethod().when(inbox).post(org.mockito.ArgumentMatchers.eq(no), any(), any(), any(), any()));
        reminders.scan();
        assertThat(count(notices)).isZero();
        reminders.scan();
        reminders.scan();
        assertThat(count(notices)).isOne();
        assertThat(count(notices + " AND remind_node='BEFORE_15D' AND unpaid_amount=20")).isOne();
        jdbc.update("UPDATE credit_risk_policy SET warn_before_days=30 WHERE policy_version='ORDER-WARNING'");
        assertThat(notifyIfDue(token, no, receipt, channel)).isFalse();
        assertThat(receipt).isEmpty();
        assertThat(notifyIfDue(token, no, receipt, channel)).isTrue();
        assertThat(notifyIfDue(token, no, receipt, channel)).isFalse();
        verify(channel, times(2)).send(key);

        // 仅模拟渠道边界。等待结果或金额不符时不可收款，也不能因消息任务超时再次催款。
        String serial = "QA-ONLINE-39799";
        var body = Map.of("version", version, "amount", 20, "transactionNo", serial);
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,price_version_no)
                VALUES(39799,'ZF39799',?,'WECHAT',?,20,'PROCESSING',1)
                """, no, serial);
        post(409, path + "/confirm", body, admin, "online-wait");
        receipt.clear();
        assertThat(notifyIfDue(token, no, receipt, channel)).isFalse();
        jdbc.update("UPDATE finance_payment_txn SET paid_at=UTC_TIMESTAMP(6),amount=19.99,status='SUCCEEDED' WHERE id=39799");
        post(409, path + "/confirm", body, admin, "online-short");
        assertThat(notifyIfDue(token, no, receipt, channel)).isFalse();
        assertThat(usedCredit()).isEqualByComparingTo("10.00");
        assertThat(count("SELECT COUNT(*) FROM finance_receipt WHERE bank_serial_no='QA-ONLINE-39799'")).isZero();
        jdbc.update("UPDATE finance_payment_txn SET amount=20 WHERE id=39799");
        post(409, path + "/confirm", Map.of("version", version, "amount", 20, "transactionNo", "QA-OTHER"),
                admin, "online-wrong");
        assertThat(notifyIfDue(token, no, receipt, channel)).isFalse();
        var posted = post(200, path + "/confirm", body, admin, "online-paid");
        assertThat(post(200, path + "/confirm", body, admin, "online-paid")).isEqualTo(posted);
        post(409, path + "/confirm", body, admin, "online-stale");
        var collected = get(200, path, admin).get("account");
        assertThat(collected.get("paymentTxnNo").asString()).isEqualTo("ZF39799");
        assertThat(collected.get("transactionNo").asString()).isEqualTo(serial);
        assertThat(collected.get("canConfirm").asBoolean()).isFalse();
        assertThat(collected.get("receiptWarning").isNull()).isTrue();
        assertThat(get(200, "/api/admin/v1/finance/receivables?keyword=" + ar, admin)
                .at("/items/0/paymentTxnNo").asString()).isEqualTo("ZF39799");
        var result = get(200, ORDERS + "/" + no, token).get("order");
        assertThat(result.get("paymentStatus").asString()).isEqualTo("PAID");
        assertThat(result.get("orderStatus")).isEqualTo(before.get("orderStatus"));
        assertThat(result.get("dueDate")).isEqualTo(before.get("dueDate"));
        assertThat(new BigDecimal(result.get("outstandingAmount").asString())).isZero();
        assertThat(notifyIfDue(token, no, receipt, channel)).isFalse();
        verifyNoMoreInteractions(channel);
        reminders.scan();
        assertThat(count(notices)).isOne();
        assertThat(usedCredit()).isEqualByComparingTo("10.00");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM finance_receipt r JOIN finance_receipt_allocation a ON a.receipt_no=r.receipt_no
                WHERE r.pay_channel='WECHAT' AND r.bank_serial_no=? AND a.receivable_no=? AND a.allocated_amount=20
                """, Integer.class, serial, ar)).isOne();
    }

    private interface ReminderChannel {
        boolean send(String key);
    }

    /** 测试替身按同一条通知回执去重。重投读取最新订单，不使用投递前缓存的提醒资格。 */
    private boolean notifyIfDue(String token, String no, java.util.Set<String> delivered, ReminderChannel channel) throws Exception {
        var current = get(200, ORDERS + "/" + no, token).get("order");
        String key = no + "/" + current.get("dueDate").asString();
        return current.get("reminderDue").asBoolean() && !delivered.contains(key) && channel.send(key) && delivered.add(key);
    }

    /** 未到期、未出库时允许提前全额还款。勿把放行、还款和签收混同。 */
    private void verifyEarlyCollection(String token) throws Exception {
        String order = jdbc.queryForObject("SELECT order_no FROM trade_order WHERE credit_term_code='NET30' AND status='TO_SHIP'", String.class);
        String ar = jdbc.queryForObject("""
                SELECT receivable_no FROM finance_receivable
                WHERE order_no=? AND status='OPEN' AND due_date > UTC_DATE()
                """, String.class, order);
        var login = post(200, "/api/admin/v1/auth/login", Map.of("username", "qa-credit-checkout", "password", PASSWORD), null, null);
        var admin = login.get("accessToken").asString();
        var path = "/api/admin/v1/finance/receivables/" + ar;
        var account = get(200, path, admin).path("account");
        assertThat(account.path("canConfirm").asBoolean()).isTrue();
        var version = account.get("version").asLong();
        post(400, path + "/confirm", Map.of("version", version, "amount", 10, "transactionNo", "QA-EARLY-PARTIAL"),
                admin, "early-part");
        assertThat(usedCredit()).isEqualByComparingTo("10.00");
        var body = Map.of("version", version, "amount", 20, "transactionNo", "QA-EARLY-FULL");
        var receipt = post(200, path + "/confirm", body, admin, "early-full");
        assertThat(post(200, path + "/confirm", body, admin, "early-full")).isEqualTo(receipt);
        assertThat(usedCredit()).isEqualByComparingTo("10.00");
        assertThat(get(200, path, admin).at("/account/canConfirm").asBoolean()).isFalse();
        var detail = get(200, ORDERS + "/" + order, token);
        assertThat(detail.at("/order/paymentStatus").asString()).isEqualTo("PAID");
        assertThat(detail.at("/order/creditReleased").asBoolean()).isTrue();
        assertThat(detail.at("/order/reminderDue").asBoolean()).isFalse();
        assertThat(detail.at("/order/remindDate").isNull()).isTrue();
        assertThat(new BigDecimal(detail.at("/order/outstandingAmount").asString())).isZero();
        var settled = jdbc.queryForObject("SELECT MAX(allocated_at) FROM finance_receipt_allocation WHERE receivable_no=?",
                LocalDateTime.class, ar);
        assertThat(Instant.parse(detail.at("/order/settledAt").asString())).isEqualTo(settled.toInstant(ZoneOffset.UTC));
        assertThat(get(200, ORDERS + "?settlementMode=CREDIT&paymentStatus=PAID&keyword=" + order, token)
                .at("/items/0")).isEqualTo(detail.get("order"));
        assertThat(detail.at("/order/orderStatus").asString()).isEqualTo("PENDING_OUTBOUND");
        assertThat(detail.path("canApplyInvoice").asBoolean()).isFalse();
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
            assertThat(preview.get("content").asString()).contains("HT", "DD", term.days() + "天",
                    due.toString(), "¥40.00", "{{待确认}}").doesNotContain("未生效修订");
            assertThat(preview.get("signable").asBoolean()).isFalse();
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
        assertThat(orderCommands.awaitingSignature(null, 50)).isEmpty();
        assertThat(count("SELECT COUNT(*) FROM trade_order WHERE status='PENDING_SIGN'")).isZero();
        assertThat(count("SELECT COUNT(*) FROM trade_order_admin_request WHERE action_code='CREATE_FULFILLMENT'")).isOne();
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
        assertThat(count("SELECT COUNT(*) FROM credit_movement")).isZero();
        assertThat(usedCredit()).isEqualByComparingTo("10.00");
        var detail = get(200, ORDERS + "/" + orderNo, token);
        assertThat(detail.at("/order/orderStatus").asString()).isEqualTo("PENDING_OUTBOUND");
        assertThat(detail.at("/order/paymentStatus").asString()).isEqualTo("UNPAID");
        assertThat(detail.get("canApplyInvoice").asBoolean()).isFalse();
        assertThat(detail.toString()).doesNotContain("QA-URGENT", "QA-CREDIT-TASK");
        verifyNoMoreInteractions(warehouse);
    }

    private static String testInk() throws Exception {
        var canvas = new BufferedImage(1200, 420, BufferedImage.TYPE_INT_ARGB);
        var draw = canvas.createGraphics();
        draw.setColor(java.awt.Color.BLACK);
        draw.drawPolyline(new int[]{50, 90, 300, 250}, new int[]{200, 60, 190, 70}, 4);
        draw.dispose();
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(canvas, "png", bytes);
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    private JsonNode resultFor(String token, String key, int expected) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + ORDERS + "/submission-result"))
                .header("Authorization", "Bearer " + token).header("Idempotency-Key", key).GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(expected);
        return json.readTree(response.body());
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

    // 隔离虚拟机曾在核验与提交间校时超过一秒。等待数据库确认生效 1.5 秒，仍只提交一次，不更改授权。
    private void awaitVerificationTime(String challenge) {
        await().pollDelay(Duration.ZERO).atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("""
                        SELECT COUNT(*) FROM trade_club_order_verification
                        WHERE challenge_no=? AND status='VERIFIED'
                          AND verified_at <= UTC_TIMESTAMP(6) - INTERVAL 1500000 MICROSECOND
                          AND expires_at > UTC_TIMESTAMP(6) AND order_no IS NULL
                        """, Integer.class, challenge)).isEqualTo(1));
    }

    private JsonNode post(int expected, String path, Map<String, ?> body, String token, String key) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (expected == 200 && path.endsWith("/quote/contract-seal")) {
            assertThat(response.headers().firstValue("Cache-Control")).hasValue("private, no-store");
        }
        var result = json.readTree(response.body());
        assertThat(response.statusCode()).as("HTTP trace %s, %s, %s", response.headers().firstValue("X-Trace-Id"),
                result.path("code").asString(""), result.path("detail").asString("")).isEqualTo(expected);
        return result;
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
                VALUES (39754,'QA-CREDIT-CLUB',?,'7c6f0631ce704d29b897b9874a4217f0','only-test-fixture','VERIFIED',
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
        jdbc.update("""
                INSERT INTO credit_payment_term_option (id,term_code,term_name,credit_days,contract_template_code)
                VALUES (39751,'ZQ39751','测试30天账期',30,'MB39751')
                """);
        jdbc.update("""
                INSERT INTO credit_account (id,club_code,credit_limit,used_amount,frozen_amount)
                VALUES (39752,'QA-CREDIT-CLUB',150,10,20)
                """);
        jdbc.update("""
                INSERT INTO contract_template_version (id,template_code,version_no,title,content_html,status,activated_at)
                VALUES (39753,'MB39751',1,'验收账期合同','<p>验收合同 提前 {{提醒天数}} 天</p>','DRAFT',NULL)
                """);
    }
}
