package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.rigour.mall.integration.cos.CosObjectStorage;
import java.math.BigDecimal;
import java.util.List;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;

/** 仅使用容器内样本检查可选档位与本人合同权限，查询不签署、不放行、不新增授信或占用。 */
class MiniCreditQueryWorkflowTest extends AdminHttpTestSupport {
    private static final String CONTRACTS = "/order-contracts";
    private static final String OPTIONS = "/order-credit-options";
    private static final String CONTRACT = "/orders/DD48141/contract";
    private static final String PDF = "mall/private/contracts/qa.pdf";
    private final HttpClient http = HttpClient.newHttpClient();
    @Autowired StringRedisTemplate tokens;
    @MockitoSpyBean CosObjectStorage storage;

    @Test
    void realTimeTermsFollowAuthorizationAndPublishedVersionsButExistingOrderKeepsItsTerms() throws Exception {
        members();
        terms();
        String manager = token(48101);
        String owner = token(48102);
        String personal = token(48103);
        get(null, OPTIONS, 401);
        get(manager, OPTIONS + "?clubId=0", 400);
        get(manager, OPTIONS + "?clubId=9999999999999999999", 400);
        get(manager, OPTIONS + "?clubId=48111", 404);
        get(token(48104), OPTIONS, 403);
        var own = get(personal, OPTIONS, 200);
        assertThat(own.path("clubId").isNull()).isTrue();
        for (String field : List.of("availableAmount", "creditLimit", "usedAmount", "frozenAmount")) {
            assertThat(own.path(field).isNull()).as(field).isTrue();
        }
        assertThat(own.path("items").isEmpty()).isTrue();
        var result = get(manager, OPTIONS, 200);
        assertThat(result.path("clubId").asString()).isEqualTo("48110");
        assertThat(result.path("availableAmount").asInt()).isEqualTo(120);
        assertThat(result.path("creditLimit").decimalValue()).isEqualByComparingTo("150.00");
        assertThat(result.path("usedAmount").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(result.path("frozenAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(result.path("items").size()).isEqualTo(1);
        assertThat(result.at("/items/0/sellerName").asString()).isEqualTo("瑞盖体育商城");
        assertThat(result.at("/items/0/templateVersion").asInt()).isEqualTo(1);
        assertThat(result.at("/items/0/termCode").asString()).isEqualTo("ZQ48122");
        assertThat(get(owner, OPTIONS + "?clubId=48110", 200)).isEqualTo(result);
        jdbc.update("""
                INSERT INTO customer_club_purchase_role (id,club_id,user_id,role_type,member_name,member_phone,effective_at)
                VALUES (48116,48111,48101,'MANAGER','测试店长','13800000171',UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
        get(manager, OPTIONS, 400);
        var other = get(manager, OPTIONS + "?clubId=48111", 200);
        assertThat(other.path("items").isEmpty()).isTrue();
        for (String field : List.of("availableAmount", "creditLimit", "usedAmount", "frozenAmount")) {
            assertThat(other.path(field).isNull()).as(field).isTrue();
        }
        var selected = OPTIONS + "?clubId=48110";
        jdbc.update("UPDATE credit_account SET frozen_amount=139.99 WHERE id=48121");
        var lastCent = get(manager, selected, 200);
        assertThat(lastCent.path("availableAmount").decimalValue()).isEqualByComparingTo("0.01");
        assertThat(lastCent.path("frozenAmount").decimalValue()).isEqualByComparingTo("139.99");
        assertThat(lastCent.path("usedAmount").decimalValue()).isEqualByComparingTo("10.00");
        jdbc.update("UPDATE credit_account SET frozen_amount=140 WHERE id=48121");
        var exhausted = get(manager, selected, 200);
        assertThat(exhausted.path("items").isEmpty()).isTrue();
        assertThat(exhausted.path("availableAmount").decimalValue()).isEqualByComparingTo("0");
        assertThat(exhausted.path("usedAmount").decimalValue()).isEqualByComparingTo("10");
        assertThat(exhausted.path("frozenAmount").decimalValue()).isEqualByComparingTo("140");
        jdbc.update("UPDATE credit_account SET frozen_amount=20 WHERE id=48121");
        jdbc.update("UPDATE contract_template_version SET status='RETIRED' WHERE id=48131");
        assertThat(get(manager, selected, 200).path("items").isEmpty()).isTrue();
        jdbc.update("UPDATE contract_template_version SET activated_at=UTC_TIMESTAMP(6),seller_name='新版供货方' WHERE id=48132");
        jdbc.update("UPDATE credit_payment_term_option SET credit_days=15 WHERE id=48122");
        var latest = get(manager, selected, 200);
        assertThat(latest.at("/items/0/sellerName").asString()).isEqualTo("新版供货方");
        assertThat(latest.at("/items/0/templateVersion").asInt()).isEqualTo(2);
        assertThat(latest.at("/items/0/creditTermDays").asInt()).isEqualTo(15);
        jdbc.update("UPDATE customer_club_purchase_role SET status='REVOKED' WHERE id=48112");
        get(manager, selected, 404);
        verifyContract(manager, owner, personal);
    }

    private void verifyContract(String manager, String owner, String personal) throws Exception {
        jdbc.update("""
                INSERT INTO trade_order (id, order_no, order_type, pay_mode, user_no, club_code, goods_amount,
                    discount_amount, payable_amount, status, credit_term_code, credit_term_days, created_at)
                VALUES (48141,'DD48141','CLUB','CREDIT','QA-TERM-A','QA-STORE-A',90,0,90,
                        'PENDING_SIGN','ZQ48122',7,'2026-12-14 16:30:00')
                """);
        jdbc.update("""
                INSERT INTO contract_order_agreement (id, contract_no, order_no, club_code, template_code,
                    template_version_no, contract_amount, credit_days, due_date)
                VALUES (48142,'HT48141','DD48141','QA-STORE-A','MB48122',1,90,7,'2026-12-22')
                """);
        get(null, CONTRACTS, 401);
        get(token(48104), CONTRACTS, 403);
        get(token(48104), CONTRACT, 403);
        get(manager, CONTRACTS + "?status=SIGNED", 400);
        get(manager, CONTRACTS + "?page=0", 400);
        get(manager, CONTRACTS + "?size=101", 400);
        assertThat(get(owner, CONTRACTS, 200).get("total").asLong()).isZero();
        assertThat(get(personal, CONTRACTS, 200).get("items")).isEmpty();
        var historical = get(manager, CONTRACTS + "?status=PENDING_SIGN", 200);
        assertThat(historical.at("/counts/pendingSign").asInt()).isOne();
        assertThat(historical.at("/items/0/signedAt").isNull()).isTrue();
        assertThat(historical.at("/items/0/title").asString()).isEqualTo("旧版");
        assertThat(historical.at("/items/0/contractNo").asString()).isEqualTo("HT48141");
        assertThat(historical.at("/items/0/status").asString()).isEqualTo("PENDING_SIGN");
        get(null, CONTRACT, 401);
        get(owner, CONTRACT, 404);
        get(personal, CONTRACT, 404);
        var preview = get(manager, CONTRACT, 200);
        var waiting = get(manager, "/orders?keyword=DD48141", 200).at("/items/0");
        assertThat(waiting.get("creditReleased").asBoolean()).isFalse();
        assertThat(waiting.get("outstandingAmount").isNull()).isTrue();
        assertThat(waiting.get("settledAt").isNull()).isTrue();
        assertThat(waiting.get("reminderDue").asBoolean()).isFalse();
        assertThat(waiting.get("remindDate").isNull()).isTrue();
        assertThat(preview.path("status").asString()).isEqualTo("PENDING_SIGN");
        assertThat(preview.path("effectiveAt").asString()).isEqualTo("2026-12-14T16:30:00Z");
        assertThat(preview.path("creditDays").asInt()).isEqualTo(7);
        assertThat(preview.path("dueDate").asString()).isEqualTo("2026-12-22");
        assertThat(preview.path("versionNo").asInt()).isEqualTo(1);
        assertThat(preview.path("content").asString()).contains("HT48141", "DD48141", "¥90.00", "2026-12-22");
        assertThat(preview.at("/unresolvedVariables/0").asString()).isEqualTo("俱乐部名称");
        assertThat(preview.path("contractFile").isNull()).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM trade_order WHERE id=48141", String.class))
                .isEqualTo("PENDING_SIGN");
        assertThat(jdbc.queryForObject("SELECT used_amount FROM credit_account WHERE id=48121", BigDecimal.class))
                .isEqualByComparingTo("10.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_movement", Integer.class)).isZero();
        jdbc.update("UPDATE contract_order_agreement SET credit_days=8 WHERE id=48142");
        get(manager, CONTRACT, 409);
        assertThat(get(manager, CONTRACTS, 200).at("/counts/review").asInt()).isOne();
        jdbc.update("UPDATE contract_order_agreement SET credit_days=7,club_code='QA-STORE-B' WHERE id=48142");
        get(manager, CONTRACT, 404);

        assertThat(get(manager, CONTRACTS, 200).get("total").asLong()).isZero();
        // 仅为隔离测试库提供预先已签的记录，接口本身始终只读。
        jdbc.update("""
                UPDATE contract_order_agreement SET club_code='QA-STORE-A', status='SIGNED', signed_at=UTC_TIMESTAMP(6),
                    signer_user_no='QA-TERM-B',signed_pdf=JSON_OBJECT('file_key',?,'url','') WHERE id=48142
                """, PDF);
        jdbc.update("UPDATE trade_order SET status='TO_SHIP' WHERE id=48141");
        get(manager, CONTRACT, 404);
        get(owner, CONTRACT, 404);
        assertThat(get(manager, CONTRACTS, 200).get("total").asLong()).isZero();
        assertThat(get(owner, CONTRACTS, 200).get("total").asLong()).isZero();
        jdbc.update("UPDATE contract_order_agreement SET signer_user_no='QA-TERM-A' WHERE id=48142");
        doReturn("https://test.invalid/one", "https://test.invalid/two").when(storage).signPrivateGet(PDF);
        var signed = get(manager, CONTRACT, 200);
        assertThat(signed.path("status").asString()).isEqualTo("SIGNED");
        assertThat(signed.path("sealUrl").isNull()).isTrue();
        assertThat(signed.at("/contractFile/url").asString()).isEqualTo("https://test.invalid/one");
        assertThat(get(manager, CONTRACT, 200).at("/contractFile/url").asString()).isEqualTo("https://test.invalid/two");
        verifyContractStages(manager);
        jdbc.update("UPDATE contract_order_agreement SET status='VOID' WHERE id=48142");
        assertThat(get(manager, CONTRACTS, 200).get("total").asLong()).isOne();
        get(manager, CONTRACT, 404);
        verify(storage, times(2)).signPrivateGet(PDF);
    }

    private void verifyContractStages(String manager) throws Exception {
        // 无应收不能按下单或签约时间推断已结清。
        assertThat(get(manager, CONTRACTS, 200).at("/items/0/status").asString()).isEqualTo("REVIEW");
        var today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
        jdbc.update("UPDATE contract_order_agreement SET due_date=? WHERE id=48142", today);
        jdbc.update("""
                INSERT INTO trade_order (id, order_no, order_type, pay_mode, user_no, club_code, goods_amount,
                    discount_amount, payable_amount, status, credit_term_code, credit_term_days, created_at)
                VALUES (48143,'DD48143','CLUB','CREDIT','QA-TERM-A','QA-STORE-A',80,0,80,
                        'COMPLETED','ZQ48122',7,'2026-12-14 16:30:00')
                """);
        jdbc.update("""
                INSERT INTO contract_order_agreement (id,contract_no,order_no,club_code,template_code,
                    template_version_no,contract_amount,credit_days,due_date,status,signer_user_no,signed_at,signed_snapshot)
                VALUES (48144,'HT48143','DD48143','QA-STORE-A','MB48122',1,80,7,?,'SIGNED','QA-TERM-A',
                        '2026-12-14 16:30:00',JSON_OBJECT('title','签署快照','content','签署正文','credit_limit',150))
                """, today.minusDays(1));
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,due_date)
                VALUES (48145,'AR48145','DD48141','QA-STORE-A',90,?),(48146,'AR48146','DD48143','QA-STORE-A',80,?)
                """, today, today.minusDays(1));
        String reminders = "/credit-reminders";
        get(null, reminders, 401);
        get(manager, reminders + "?size=101", 400);
        assertThat(get(manager, reminders, 200).get("total").asLong()).isZero();
        jdbc.update("""
                INSERT INTO credit_repayment_reminder
                     (id,order_no,club_code,remind_node,due_date,unpaid_amount,channel,status,sent_at)
                VALUES (48191,'DD48143','QA-STORE-A','DUE_DAY',?,80,'MINI_INBOX','SENT',UTC_TIMESTAMP(6)),
                       (48192,'DD48143','QA-STORE-A','BEFORE_3D',?,80,'SMS','SENT',UTC_TIMESTAMP(6)),
                       (48193,'DD48143','QA-STORE-A','OVERDUE_1D',?,80,'MINI_INBOX','FAILED',NULL)
                """, today.minusDays(1), today.minusDays(1), today.minusDays(1));
        var notices = get(manager, reminders + "?orderNo=DD48143", 200);
        assertThat(notices.get("total").asLong()).isOne();
        assertThat(notices.at("/items/0/remindNode").asString()).isEqualTo("DUE_DAY");
        assertThat(get(token(48102), reminders, 200).get("total").asLong()).isZero();
        assertThat(get(manager, reminders + "?orderNo=DD48141", 200).get("total").asLong()).isZero();
        var first = get(manager, CONTRACTS + "?size=1", 200);
        assertThat(first.at("/items/0/creditLimit").decimalValue()).isEqualByComparingTo("150");
        assertThat(first.at("/items/0/amount").decimalValue()).isEqualByComparingTo("80");
        assertThat(first.get("total").asInt()).isEqualTo(2);
        assertThat(first.at("/items/0/orderNo").asString()).isEqualTo("DD48143");
        assertThat(first.at("/items/0/title").asString()).isEqualTo("签署快照");
        assertThat(first.at("/items/0/status").asString()).isEqualTo("EXPIRED");
        assertThat(first.toString()).doesNotContain("签署正文", "file_key", "contractFile", "signature", "verifiedPhone");
        var second = get(manager, CONTRACTS + "?size=1&page=2", 200);
        assertThat(second.at("/items/0/creditLimit").isNull()).isTrue();
        assertThat(second.at("/items/0/status").asString()).isEqualTo("ACTIVE");
        assertThat(second.get("counts")).isEqualTo(first.get("counts"));
        var active = get(manager, CONTRACTS + "?status=ACTIVE", 200);
        assertThat(active.get("total").asInt()).isOne();
        assertThat(active.at("/counts/all").asInt()).isEqualTo(2);
        assertThat(active.at("/counts/expired").asInt()).isOne();
        var beyond = get(manager, CONTRACTS + "?status=EXPIRED&size=100&page=2147483647", 200);
        assertThat(beyond.get("items")).isEmpty();
        assertThat(beyond.get("total").asLong()).isOne();

        jdbc.update("UPDATE finance_receivable SET received_amount=20,status='PARTIAL_PAID' WHERE id=48146");
        assertThat(get(manager, CONTRACTS + "?status=EXPIRED", 200).get("total").asLong()).isOne();
        jdbc.update("UPDATE finance_receivable SET adjusted_amount=5,received_amount=75,status='PAID' WHERE id=48146");
        jdbc.update("UPDATE finance_receivable SET adjusted_amount=90,status='CLOSED' WHERE id=48145");
        var settled = get(manager, CONTRACTS + "?status=SETTLED", 200);
        assertThat(settled.at("/counts/expired").asInt()).isZero();
        assertThat(settled.at("/counts/settled").asInt()).isEqualTo(2);
        assertThat(settled.get("items").size()).isEqualTo(2);
        String path = "/orders/DD48143/contract";
        var archive = get(manager, path, 200);
        assertThat(archive.path("content").asString()).isEqualTo("签署正文");
        assertThat(archive.path("sealUrl").isNull()).isTrue();
        jdbc.update("UPDATE trade_order SET status='CANCELLED',cancelled_at=UTC_TIMESTAMP(6) WHERE id=48143");
        assertThat(get(manager, path, 200)).isEqualTo(archive);
        jdbc.update("UPDATE trade_order SET status='COMPLETED',cancelled_at=NULL WHERE id=48143");
        jdbc.update("UPDATE finance_receivable SET received_amount=76 WHERE id=48146");
        assertThat(get(manager, CONTRACTS, 200).at("/counts/review").asInt()).isOne();
    }

    private JsonNode get(String token, String path, int status) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/mini/v1/trade" + path))
                .timeout(Duration.ofSeconds(20));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        var response = http.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(path + " " + response.body()).isEqualTo(status);
        if (status == 200 && path.startsWith("/orders?")) {
            assertThat(response.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");
        } else if (status == 200) {
            assertThat(response.headers().firstValue("Cache-Control")).contains("private, no-store");
        }
        return json.readTree(response.body());
    }

    private String token(long userId) {
        byte[] opaque = new byte[32];
        new SecureRandom().nextBytes(opaque);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(opaque);
        tokens.opsForValue().set("rigour:mall:auth:mini:token:" + token, userId + "|1", Duration.ofMinutes(10));
        return token;
    }

    private void members() {
        jdbc.update("""
                INSERT INTO identity_user (id,user_no,display_name,verified_phone,phone_verified_at)
                VALUES (48101,'QA-TERM-A','测试店长','13800000171',UTC_TIMESTAMP(6)),
                       (48102,'QA-TERM-B','测试负责人','13800000172',UTC_TIMESTAMP(6)),
                       (48103,'QA-TERM-C','普通会员','13800000173',UTC_TIMESTAMP(6)),
                       (48104,'QA-TERM-D','未认证会员',NULL,NULL)
                """);
        jdbc.update("""
                INSERT INTO customer_club (id,club_code,name)
                VALUES (48110,'QA-STORE-A','测试门店甲'),(48111,'QA-STORE-B','测试门店乙')
                """);
        jdbc.update("""
                INSERT INTO customer_club_purchase_role (id,club_id,user_id,role_type,member_name,member_phone,effective_at)
                VALUES (48112,48110,48101,'MANAGER','测试店长','13800000171',UTC_TIMESTAMP(6) - INTERVAL 1 DAY),
                       (48113,48110,48102,'OWNER','测试负责人','13800000172',UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
    }

    private void terms() {
        jdbc.update("""
                INSERT INTO credit_account (id,club_code,credit_limit,used_amount,frozen_amount)
                VALUES (48121,'QA-STORE-A',150,10,20)
                """);
        jdbc.update("""
                INSERT INTO credit_payment_term_option (id,term_code,term_name,credit_days,contract_template_code,enabled)
                VALUES (48122,'ZQ48122','7 天账期',7,'MB48122',1),(48123,'ZQ48123','已停用',20,'MB48123',0),
                       (48124,'ZQ48124','未发布',20,'MB48124',1)
                """);
        jdbc.update("""
                INSERT INTO contract_template_version (id,template_code,version_no,title,content_html,status,activated_at)
                VALUES (48131,'MB48122',1,'旧版','{{合同编号}} {{订单编号}} {{应付金额}} {{账期到期日}} {{俱乐部名称}}',
                        'ACTIVE',UTC_TIMESTAMP(6) - INTERVAL 1 DAY),
                       (48132,'MB48122',2,'新版','新模板','ACTIVE',UTC_TIMESTAMP(6) + INTERVAL 1 DAY),
                       (48133,'MB48124',1,'未生效模板','草稿','DRAFT',NULL),
                       (48134,'MB48123',1,'停用档位','已生效模板','ACTIVE',UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
    }
}
