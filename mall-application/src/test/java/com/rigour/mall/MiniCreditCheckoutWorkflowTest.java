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
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.usecase.trade.checkout.SignedContractArchive;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.rigour.mall.integration.sms.OrderApprovalSms;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import java.time.Instant;
import javax.imageio.ImageIO;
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
    @MockitoBean OrderFulfillment warehouse;
    @MockitoBean OrderApprovalSms sms;
    @MockitoBean FileStorage files;
    @MockitoSpyBean SignedContractArchive archive;
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void bindsOnlyValidApprovalAndRollsBackCreditAndCartUntilOrderIsCreated() throws Exception {
        seed();
        when(sms.ready()).thenReturn(true);
        org.mockito.Mockito.doReturn(true).when(archive).ready();
        when(files.upload(any(), any())).thenAnswer(call -> {
            var upload = call.getArgument(0, FileStorage.Upload.class);
            assertThat(upload.bucket()).isEqualTo(FileStorage.Bucket.PRIVATE);
            assertThat(upload.uploaderId()).isEqualTo(BUYER);
            var bytes = call.getArgument(1, java.io.InputStream.class).readAllBytes();
            assertThat(bytes.length).isEqualTo(upload.size());
            return new FileStorage.Metadata(10L, upload.bucket(), "private/" + UUID.randomUUID() + "/" + upload.originalName(),
                    upload.originalName(), upload.mimeType(), bytes.length,
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), upload.uploader(),
                    upload.uploaderId(), Instant.EPOCH);
        });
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

        jdbc.update("""
                INSERT INTO contract_signing_authority (id,club_code,signer_user_no,buyer_name,buyer_code,seller_name,
                      seller_code,signer_name,authorization_no,status,verified_at)
                VALUES (39780,'QA-CREDIT-CLUB','QA-CREDIT-BUYER','测试采购主体','QA-B','测试销售主体',
                      'QA-S','测试签约人','QA-A','VERIFIED',UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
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

        assertThat(post(409, ORDERS, submission, token, ORDER_KEY).get("detail").asString()).contains("手写签署");
        var digest = quote.at("/contractPreview/agreementDigest").asString();
        assertThat(digest).matches("[a-f0-9]{64}");
        submission.put("creditSignature", Map.of("agreementDigest", "0".repeat(64), "signaturePngBase64", "invalid"));
        post(409, ORDERS, submission, token, ORDER_KEY);
        submission.put("creditSignature", Map.of("agreementDigest", digest, "signaturePngBase64", "invalid"));
        post(400, ORDERS, submission, token, ORDER_KEY);
        assertQuoteHasNoSideEffects();
        jdbc.update("UPDATE contract_signing_authority SET status='REVOKED' WHERE id=39780");
        post(409, ORDERS, submission, token, ORDER_KEY);
        assertThat(post(200, ORDERS + "/quote", checkout, token, null).at("/contractPreview/signable").asBoolean()).isFalse();
        jdbc.update("UPDATE contract_signing_authority SET status='VERIFIED' WHERE id=39780");
        jdbc.update("UPDATE contract_template_version SET title='新合同' WHERE id=39753");
        post(409, ORDERS, submission, token, ORDER_KEY);
        jdbc.update("UPDATE contract_template_version SET title='验收账期合同' WHERE id=39753");
        submission.put("creditSignature", Map.of("agreementDigest", digest, "signaturePngBase64", testInk()));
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
        jdbc.update("UPDATE credit_account SET used_amount=120.00 WHERE id=39752");
        var insufficient = post(409, ORDERS, submission, token, ORDER_KEY);
        assertThat(insufficient.get("code").asString()).isEqualTo("STATE_CONFLICT");
        assertThat(insufficient.get("detail").asString()).contains("账期额度不足", "更换支付方式");
        assertNoCommittedOrder();
        assertThat(cartQuantity()).isEqualTo(3);
        assertThat(usedCredit()).isEqualByComparingTo("120.00");

        jdbc.update("UPDATE credit_account SET used_amount=10.00 WHERE id=39752");
        // 不使用预置验证码成交。真实 HTTP 发起授权和校验，短信仅发送到进程内替身。
        String checks = "/api/mini/v1/trade/order-approvals/";
        var sent = post(200, checks + "send", Map.of("order", checkout, "quoteToken", quoteToken), token, null);
        var code = ArgumentCaptor.forClass(String.class);
        var challenge = sent.get("challengeNo").asString();
        verify(sms).send(org.mockito.ArgumentMatchers.eq(OWNER_PHONE), org.mockito.ArgumentMatchers.eq(challenge), code.capture());
        var granted = post(200, checks + "verify", Map.of("order", checkout, "quoteToken", quoteToken,
                "challengeNo", challenge, "code", code.getValue()), token, null);
        submission.put("approvalToken", granted.get("approvalToken").asString());
        assertQuoteHasNoSideEffects();
        resultFor(token, ORDER_KEY, 404);
        // 洛阳无同城仓，总部仓在报价后暂停。允许按已确认的金额下单，不挪用郑州仓。
        jdbc.update("UPDATE supply_warehouse SET status='DISABLED' WHERE warehouse_code='QA-CREDIT-HQ'");
        // 模拟上传期间另一订单占用额度。归档完成后必须重新锁定复核并在事务结束后补偿。
        org.mockito.Mockito.doAnswer(call -> {
            var files = call.callRealMethod();
            jdbc.update("UPDATE credit_account SET used_amount=120.00 WHERE id=39752");
            return files;
        }).doCallRealMethod().when(archive).store(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong(),
                any(), any(), any(), any());
        post(409, ORDERS, submission, token, ORDER_KEY);
        verify(archive).discard(any(), any());
        assertNoCommittedOrder();
        assertThat(cartQuantity()).isEqualTo(3);
        jdbc.update("UPDATE credit_account SET used_amount=10 WHERE id=39752");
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
                WHERE a.signer_user_no=o.user_no AND t.id=39753 AND a.status='SIGNED' AND a.signed_at<=o.created_at
                  AND a.signature_image->>'$.file_key' LIKE '%.png' AND a.signed_pdf->>'$.file_key' LIKE '%.pdf'
                  AND LENGTH(a.signed_snapshot->>'$.document_sha256')=64 AND a.signed_snapshot->>'$.approval_hash'=v.approval_token_hash
                """)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM credit_reservation")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM credit_movement")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM contract_order_agreement")).isEqualTo(1);
        assertThat(usedCredit()).isEqualByComparingTo("50.00");
        assertThat(cartQuantity()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT order_no FROM trade_club_order_verification WHERE order_no=?", String.class, orderNo))
                .isEqualTo(orderNo);
        assertThat(jdbc.queryForObject("SELECT reserved_amount FROM credit_reservation WHERE order_no=? AND status='RESERVED'",
                BigDecimal.class, orderNo)).isEqualByComparingTo("40.00");
        assertThat(jdbc.queryForObject("SELECT after_used_amount FROM credit_movement WHERE biz_type='RESERVE' AND biz_no=?",
                BigDecimal.class, orderNo)).isEqualByComparingTo("50.00");
        assertThat(jdbc.queryForObject("SELECT status FROM contract_order_agreement WHERE order_no=?", String.class, orderNo))
                .isEqualTo("SIGNED");
        jdbc.update("UPDATE contract_template_version SET title='修改后的标题',content_html='已改正文',status='RETIRED' WHERE id=39753");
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
        var signedContract = get(200, ORDERS + "/" + orderNo + "/contract", token);
        assertThat(signedContract.path("content")).isEqualTo(quote.at("/contractPreview/content"));
        assertThat(signedContract.path("title").asString()).isEqualTo("验收账期合同");
        assertThat(signedContract.path("content").asString()).contains(orderNo, "测试采购主体", "测试销售主体", "测试签约人", "QA-CREDIT-SKU");
        get(404, ORDERS + "/" + orderNo + "/contract", issueMiniToken(39702L));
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
        assertThat(creditSummary.get("creditReleased").asBoolean()).isTrue();
        assertThat(new BigDecimal(creditSummary.get("outstandingAmount").asString())).isEqualByComparingTo("40.00");
        assertThat(creditSummary.get("settledAt").isNull()).isTrue();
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
        verifyEachTermAndClubCash(token);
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
        for (String code : List.of("COD", "NET15", "NET30", "CASH")) {
            boolean cash = code.equals("CASH");
            if ("NET15".equals(code)) {
                // 从单盒换成四盒一箱，保持每个销售单位的售价和授信占用不变。
                jdbc.update("UPDATE catalog_sku SET base_price=5.00,pieces_per_box=4,version=version+1 WHERE id=39731");
                jdbc.update("UPDATE catalog_listing SET sale_unit_mode='CASE',box_qty=4,case_pack_qty=4,version=version+1 WHERE id=39741");
            }
            var order = new LinkedHashMap<String,Object>();
            order.put("addressId", "39713");
            order.put("clubId", "39710");
            order.put("settlementMode", cash ? "CASH" : "CREDIT");
            order.put("items", List.of(Map.of("offerId", OFFER, "skuCode", "QA-CREDIT-SKU", "quantity", 1)));
            if (!cash) order.put("termCode", code);
            else {
                jdbc.update("UPDATE contract_signing_authority SET status='REVOKED' WHERE id=39780");
                org.mockito.Mockito.doReturn(false).when(archive).ready();
                var options = get(200, "/api/mini/v1/trade/order-credit-options?clubId=39710", token);
                assertThat(options.path("signingReady").asBoolean()).isFalse();
                assertThat(options.path("defaultTermCode").asString()).isEqualTo("CASH");
                assertThat(options.path("cashEnabled").asBoolean()).isTrue();
            }
            var before = checkoutState();
            var quote = post(200, ORDERS + "/quote", order, token, null);
            assertThat(quote.path("approvalRequired").asBoolean()).isTrue();
            String quoteToken = quote.path("quoteToken").asString();
            // 服务在报价后不可用，三档签约与俱乐部现金验证都不得继续建单。
            when(sms.ready()).thenReturn(false);
            var unavailable = post(cash ? 503 : 409, checks + "send",
                    Map.of("order", order, "quoteToken", quoteToken), token, null);
            if (cash) {
                assertThat(quote.get("contractPreview").isNull()).isTrue();
                assertThat(unavailable.get("code").asString()).isEqualTo("ORDER_SMS_UNAVAILABLE");
            } else {
                assertThat(unavailable.get("detail").asString()).contains("短信或签署服务暂不可用");
            }
            verify(sms, times(attempts)).send(any(), any(), any());
            assertThat(checkoutState()).isEqualTo(before);
            when(sms.ready()).thenReturn(true);
            String key = "submit-" + code;
            var unapproved = new LinkedHashMap<>(order);
            unapproved.put("quoteToken", quoteToken);
            assertThat(post(403, ORDERS, unapproved, token, key).get("code").asString())
                    .isEqualTo("ORDER_APPROVAL_TOKEN_INVALID");
            assertThat(checkoutState()).as("%s 缺负责人验证", code).isEqualTo(before);
            var challenge = post(200, checks + "send", Map.of("order", order, "quoteToken", quoteToken), token, null);
            var message = ArgumentCaptor.forClass(String.class);
            verify(sms, times(++attempts)).send(any(), any(), message.capture());
            var grant = post(200, checks + "verify", Map.of("order", order, "quoteToken", quoteToken,
                    "challengeNo", challenge.get("challengeNo").asString(), "code", message.getValue()), token, null);
            order.put("approvalToken", grant.get("approvalToken").asString());
            order.put("quoteToken", quoteToken);
            if (!cash) {
                assertThat(quote.at("/contractPreview/signable").asBoolean()).isTrue();
                assertThat(post(409, ORDERS, order, token, key).get("detail").asString()).contains("手写签署");
                boolean single = "COD".equals(code);
                assertThat(quote.at("/items/0/saleUnitName").asString()).isEqualTo(single ? "小盒" : "整箱");
                assertThat(quote.at("/items/0/baseUnitQuantity").asInt()).isEqualTo(single ? 1 : 4);
                assertThat(new BigDecimal(quote.get("payableAmount").asString())).isEqualByComparingTo("20.00");
                assertThat(quote.at("/contractPreview/content").asString())
                        .contains(single ? "¥20.00 × 1 小盒" : "¥20.00 × 1 整箱（每整箱 4 小盒）");
                order.put("creditSignature", Map.of("agreementDigest", quote.at("/contractPreview/agreementDigest").asString(),
                        "signaturePngBase64", testInk()));
            }
            resultFor(token, key, 404);
            assertThat(checkoutState()).as("%s 正式提交前", code).isEqualTo(before);
            var result = post(201, ORDERS, order, token, key);
            assertThat(post(200, ORDERS, order, token, key)).isEqualTo(result);
            assertThat(resultFor(token, key, 200)).isEqualTo(result);
            assertThat(result.get("nextAction").asString()).isEqualTo(cash ? "PAY" : "VIEW_ORDER");
            if (cash) {
                assertThat(result.get("contractNo").isNull()).isTrue();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_reservation WHERE order_no=?",
                        Long.class, result.get("orderNo").asString())).isZero();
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
                int days = Map.of("COD", 7, "NET15", 15, "NET30", 30).get(code);
                assertThat(contract.get("creditDays").asInt()).isEqualTo(days);
                assertThat(jdbc.queryForObject("""
                        SELECT COUNT(*) FROM trade_order o
                        JOIN contract_order_agreement a ON a.order_no=o.order_no AND a.signer_user_no=o.user_no
                        JOIN finance_receivable f ON f.order_no=o.order_no AND f.due_date=a.due_date
                        JOIN credit_reservation r ON r.order_no=o.order_no AND r.reserved_amount=o.payable_amount
                        JOIN trade_club_order_verification v ON v.order_no=o.order_no AND v.buyer_no=o.user_no
                        WHERE o.order_no=? AND o.credit_term_code=? AND o.status='TO_SHIP'
                          AND a.status='SIGNED' AND a.signed_at<=o.created_at AND f.receivable_amount=o.payable_amount
                          AND DATEDIFF(a.due_date,DATE_ADD(o.created_at, INTERVAL 8 HOUR))=?
                        """, Long.class, result.get("orderNo").asString(), code, days)).as(code).isOne();
            }
        }
        assertThat(usedCredit()).isEqualByComparingTo("110.00");
        verifyEarlyCollection(token);
        assertThat(count("SELECT COUNT(*) FROM contract_order_agreement WHERE status='SIGNED'")).isEqualTo(4);
        assertThat(count("SELECT COUNT(*) FROM trade_order WHERE status='PENDING_SIGN'")).isZero();
        assertThat(count("SELECT COUNT(*) FROM finance_receivable WHERE status='OPEN' AND received_amount=0")).isEqualTo(4);
        assertThat(cartQuantity()).isEqualTo(1);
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
        assertThat(usedCredit()).isEqualByComparingTo("110.00");
        var body = Map.of("version", version, "amount", 20, "transactionNo", "QA-EARLY-FULL");
        var receipt = post(200, path + "/confirm", body, admin, "early-full");
        assertThat(post(200, path + "/confirm", body, admin, "early-full")).isEqualTo(receipt);
        assertThat(usedCredit()).isEqualByComparingTo("90.00");
        assertThat(get(200, path, admin).at("/account/canConfirm").asBoolean()).isFalse();
        var detail = get(200, ORDERS + "/" + order, token);
        assertThat(detail.at("/order/paymentStatus").asString()).isEqualTo("PAID");
        assertThat(detail.at("/order/creditReleased").asBoolean()).isTrue();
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
            var rejected = post(409, "/api/mini/v1/trade/order-approvals/send",
                    Map.of("order", request, "quoteToken", quote.get("quoteToken").asString()), token, null);
            assertThat(rejected.get("detail").asString()).contains("合同信息不完整");
            verify(sms, times(0)).send(any(), any(), any());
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
        assertThat(count("SELECT COUNT(*) FROM credit_movement")).isEqualTo(1);
        assertThat(usedCredit()).isEqualByComparingTo("50.00");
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

    private JsonNode post(int expected, String path, Map<String, ?> body, String token, String key) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("HTTP trace %s", response.headers().firstValue("X-Trace-Id")).isEqualTo(expected);
        return json.readTree(response.body());
    }

    private Map<String, Object> checkoutState() {
        return jdbc.queryForMap("""
                SELECT (SELECT COUNT(*) FROM trade_order) AS orders_count,
                       (SELECT COUNT(*) FROM trade_order_submission) AS submissions_count,
                       (SELECT COUNT(*) FROM contract_order_agreement) AS agreements_count,
                       (SELECT COUNT(*) FROM finance_receivable) AS receivables_count,
                       (SELECT COUNT(*) FROM credit_reservation) AS reservations_count,
                       (SELECT COUNT(*) FROM credit_movement) AS movements_count,
                       (SELECT COUNT(*) FROM trade_club_order_verification WHERE order_no IS NOT NULL) AS bound_approvals,
                       (SELECT used_amount FROM credit_account WHERE id=39752) AS used_credit,
                       (SELECT quantity FROM trade_cart_item WHERE id=39745) AS cart_qty
                """);
    }

    private void assertNoCommittedOrder() {
        assertThat(count("SELECT COUNT(*) FROM finance_receivable")).isZero();
        assertThat(count("SELECT COUNT(*) FROM trade_order")).isZero();
        assertThat(count("SELECT COUNT(*) FROM trade_order_submission")).isZero();
        assertThat(count("SELECT COUNT(*) FROM credit_reservation")).isZero();
        assertThat(count("SELECT COUNT(*) FROM contract_order_agreement")).isZero();
        assertThat(count("SELECT COUNT(*) FROM credit_movement")).isZero();
        assertThat(count("SELECT COUNT(*) FROM trade_club_order_verification WHERE order_no IS NOT NULL")).isZero();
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
