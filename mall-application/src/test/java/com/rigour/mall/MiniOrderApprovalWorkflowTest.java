package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.rigour.mall.customer.api.ClubDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.integration.sms.OrderApprovalSms;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderApprovals;
import com.rigour.mall.usecase.trade.checkout.ApprovalQuote;
import com.rigour.mall.usecase.trade.checkout.MiniCheckout;
import com.rigour.mall.usecase.trade.checkout.MiniOrderApprovals;
import com.rigour.mall.usecase.trade.checkout.OrderIntention;
import com.rigour.mall.usecase.trade.checkout.PurchaseLine;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 只模拟预结算复核和短信通道，实际使用 MySQL 与 Redis，绝不对外发送。 */
class MiniOrderApprovalWorkflowTest extends AdminHttpTestSupport {
    private static final String OWNER = "13800000091";
    private static final OrderIntention CREDIT = new OrderIntention(801L, 802L, 803L, OrderSettlementMode.CREDIT,
            "NET15", null, List.of(new PurchaseLine("QA-OFFER", "QA-SKU", 1)));
    @MockitoBean MiniCheckout checkout;
    @MockitoBean ClubDirectory clubs;
    @MockitoBean OrderApprovalSms sms;
    @Autowired MiniOrderApprovals service;
    @Autowired TradeOrderApprovals approvals;
    @Autowired PlatformTransactionManager transactions;
    @Autowired StringRedisTemplate tokens;
    private Instant expiry;
    private final Map<String, String> messages = new HashMap<>();

    private void stub(String buyer, String phone) {
        // 报价应从业务场景开始时生效。容器启动时间不计入报价剩余时长，否则冷启动超过 20 秒会少报一分钟。
        expiry = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(500);
        when(checkout.checkApprovalQuote(eq(CREDIT), any())).thenReturn(new ApprovalQuote(buyer, "QA-CLUB", 802L, phone, expiry));
        when(sms.ready()).thenReturn(true);
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            String number = call.getArgument(0);
            assertThat(number).isEqualTo(phone);
            assertThat(call.<Integer>getArgument(3)).isEqualTo(8);
            messages.put(call.getArgument(1), call.getArgument(2));
            return null;
        }).when(sms).send(any(), any(), any(), any());
    }

    /** 仅在本测试类的临时 Redis 中复现共享 DEV 商城账号的命令范围。 */
    @BeforeAll
    static void restrictRedisToMallCommands() throws Exception {
        var acl = redis.execInContainer("redis-cli", "ACL", "SETUSER", "default", "-@all",
                "+ping", "+hello", "+get", "+set", "+del", "+unlink", "+exists", "+expire", "+pexpire",
                "+ttl", "+pttl", "+mget", "+mset", "+incr", "+decr");
        assertThat(acl.getStdout().trim()).isEqualTo("OK");
    }

    @Test
    void differentQuotesUseOneBuyerWindowAndRetainItsExpiry() throws Exception {
        stub("QA-WINDOW", "13800000097");
        var key = "rigour:mall:trade:approval:buyer:" + digest("QA-WINDOW");
        service.send(CREDIT, "window-first");
        assertThat(tokens.getExpire(key)).isBetween(290L, 300L);
        assertThat(tokens.expire(key, java.time.Duration.ofSeconds(80))).isTrue();
        for (int i = 2; i <= 5; i++) service.send(CREDIT, "window-" + i);
        assertLimitAndReplay("window-6");
        assertThat(tokens.opsForValue().get(key)).isEqualTo("6");
        assertThat(tokens.getExpire(key)).isBetween(60L, 80L);
        assertThat(messages).hasSize(5);
    }

    @Test
    void missingClubAfterQuoteDoesNotSendOrConsumeCooldown() {
        stub("QA-REMOVED", OWNER);
        var ticket = UUID.randomUUID().toString();
        when(clubs.profile(802L)).thenThrow(BizException.notFound("俱乐部不存在或已删除"))
                .thenReturn(null);
        assertThatThrownBy(() -> service.send(CREDIT, ticket))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.reason()).isEqualTo(TradeError.CLUB_INVISIBLE));
        assertThat(messages).isEmpty();
        assertThat(service.send(CREDIT, ticket).ownerName()).isNull();
        assertThat(messages).hasSize(1);
    }

    @Test
    void challengeOnlyDisplaysOwnerForTheValidatedClubAndPhone() {
        stub("QA-NAME", OWNER);
        var profile = org.mockito.Mockito.mock(ClubDirectory.ClubItem.class);
        when(clubs.profile(802L)).thenReturn(profile);
        when(profile.id()).thenReturn(802L);
        when(profile.clubCode()).thenReturn("QA-CLUB");
        when(profile.ownerName()).thenReturn("  联调负责人  ");
        when(profile.ownerPhone()).thenReturn(OWNER);
        var ticket = UUID.randomUUID().toString();
        var challenge = service.send(CREDIT, ticket);
        assertThat(challenge.ownerName()).isEqualTo("联调负责人");
        assertThat(challenge.toString()).doesNotContain("联调负责人", OWNER, challenge.challengeNo());
        when(profile.clubCode()).thenReturn("OTHER");
        assertThat(service.send(CREDIT, ticket).ownerName()).isNull();
        when(profile.clubCode()).thenReturn("QA-CLUB");
        when(profile.ownerPhone()).thenReturn("13800000092");
        assertThat(service.send(CREDIT, ticket).ownerName()).isNull();
        assertThat(messages).hasSize(1);
    }

    @Test
    void verifiesOnceWithRetryAndInvalidatesOldChallengeOnResend() throws Exception {
        stub("QA-BUYER", OWNER);
        String ticket = UUID.randomUUID().toString();
        var first = service.send(CREDIT, ticket);
        assertThat(first.maskedPhone()).isEqualTo("138****0091");
        assertThat(first.ownerName()).isNull();
        assertThat(first.codeLength()).isEqualTo(6);
        assertThat(first.expiresAt()).isBefore(expiry).isAfter(expiry.minusSeconds(60));
        var cached = service.send(CREDIT, ticket);
        assertThat(cached.challengeNo()).isEqualTo(first.challengeNo());
        assertThat(cached.expiresAt()).isEqualTo(first.expiresAt());
        assertThat(messages).hasSize(1);
        String code = messages.get(first.challengeNo());
        assertThat(code).matches("[0-9]{6}");
        var wrong = code.startsWith("0") ? "1" + code.substring(1) : "0" + code.substring(1);
        assertThatThrownBy(() -> service.verify(CREDIT, ticket, first.challengeNo(), wrong))
                .isInstanceOf(BizException.class).hasMessageContaining("验证码错误");
        assertThatThrownBy(() -> service.verify(CREDIT, "other-quote", first.challengeNo(), code))
                .isInstanceOf(BizException.class).hasMessageContaining("失效");

        var grant = service.verify(CREDIT, ticket, first.challengeNo(), code);
        assertThat(grant.expiresAt()).isEqualTo(first.expiresAt());
        assertThat(grant).isEqualTo(service.verify(CREDIT, ticket, first.challengeNo(), code));
        var quoteHash = digest(ticket);
        var approvalHash = digest(grant.approvalToken());
        approvals.requireVerified("QA-BUYER", "QA-CLUB", OWNER, quoteHash, approvalHash);
        assertThatThrownBy(() -> approvals.requireVerified("QA-BUYER", "QA-CLUB", "13800000092", quoteHash, approvalHash))
                .isInstanceOf(BizException.class);
        var row = jdbc.queryForMap("SELECT order_no, approval_token_hash, code_hash FROM trade_club_order_verification WHERE challenge_no=?", first.challengeNo());
        assertThat(row.get("order_no")).isNull();
        assertThat(row.get("approval_token_hash")).isEqualTo(approvalHash);
        assertThat(row.get("code_hash")).isNotEqualTo(code).isNotEqualTo(digest(code));

        tokens.delete("rigour:mall:trade:approval:send:" + digest(quoteHash + ":QA-BUYER:QA-CLUB:" + OWNER));
        var second = service.send(CREDIT, ticket);
        assertThat(second.challengeNo()).isNotEqualTo(first.challengeNo());
        assertThatThrownBy(() -> service.verify(CREDIT, ticket, first.challengeNo(), code)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> approvals.requireVerified("QA-BUYER", "QA-CLUB", OWNER, quoteHash, approvalHash))
                .isInstanceOf(BizException.class);
        String secondCode = messages.get(second.challengeNo());
        String incorrect = secondCode.startsWith("0") ? "1" + secondCode.substring(1) : "0" + secondCode.substring(1);
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.verify(CREDIT, ticket, second.challengeNo(), incorrect))
                    .isInstanceOf(BizException.class).hasMessageContaining("验证码错误");
        }
        assertThatThrownBy(() -> service.verify(CREDIT, ticket, second.challengeNo(), secondCode))
                .isInstanceOf(BizException.class).hasMessageContaining("尝试次数");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order", Long.class)).isZero();
    }

    @Test
    void missingConfigurationOrRejectedReceiptDoesNotIssueValidChallenge() {
        stub("QA-OTHER", "13800000092");
        when(sms.ready()).thenReturn(false);
        assertThatThrownBy(() -> service.send(CREDIT, "disabled")).isInstanceOf(BizException.class)
                .hasMessageContaining("暂未开通");
        when(sms.ready()).thenReturn(true);
        doThrow(new BizException(ErrorCode.ORDER_SMS_UPSTREAM_FAILURE, "短信发送未确认")).when(sms).send(any(), any(), any(), any());
        assertThatThrownBy(() -> service.send(CREDIT, "failed")).isInstanceOf(BizException.class).hasMessageContaining("未确认");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_club_order_verification WHERE buyer_no='QA-OTHER'",
                Long.class)).isZero();
    }

    @Test
    void dailyLimitIsReplayedOnlyForTheCurrentAttemptWithoutIssuingAChallenge() {
        stub("QA-DAILY", "13800000099");
        String ticket = UUID.randomUUID().toString();
        doThrow(TradeError.APPROVAL_SMS_DAILY_LIMIT.exception()).when(sms).send(any(), any(), any(), any());
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(() -> service.send(CREDIT, ticket)).isInstanceOfSatisfying(BizException.class, e -> {
                assertThat(e.httpStatus()).isEqualTo(502);
                assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_SMS_DAILY_LIMIT);
            });
        }
        org.mockito.Mockito.verify(sms).send(any(), any(), any(), any());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_club_order_verification WHERE buyer_no='QA-DAILY'",
                Long.class)).isZero();
    }

    @Test
    void rejectedResendKeepsPreviousAuthorizationAndDoesNotRetryAutomatically() throws Exception {
        String owner = "13800000095";
        stub("QA-RETRY", owner);
        String ticket = UUID.randomUUID().toString();
        var first = service.send(CREDIT, ticket);
        var grant = service.verify(CREDIT, ticket, first.challengeNo(), messages.get(first.challengeNo()));
        var quoteHash = digest(ticket);
        tokens.delete("rigour:mall:trade:approval:send:" + digest(quoteHash + ":QA-RETRY:QA-CLUB:" + owner));
        doThrow(new BizException(ErrorCode.ORDER_SMS_UPSTREAM_FAILURE, "短信发送未确认"))
                .when(sms).send(any(), any(), any(), any());
        assertThatThrownBy(() -> service.send(CREDIT, ticket)).isInstanceOf(BizException.class).hasMessageContaining("未确认");
        assertThatThrownBy(() -> service.send(CREDIT, ticket)).isInstanceOf(BizException.class).hasMessageContaining("发送尚未确认");
        org.mockito.Mockito.verify(sms, org.mockito.Mockito.times(2)).send(any(), any(), any(), any());
        approvals.requireVerified("QA-RETRY", "QA-CLUB", owner, quoteHash, digest(grant.approvalToken()));
    }

    @Test
    void shortQuoteDoesNotSendOrChargeQuotaAndExpiredApprovalCannotUseRemainingQuoteTime() throws Exception {
        stub("QA-SHORT", "13800000094");
        var expiring = new ApprovalQuote("QA-SHORT", "QA-CLUB", 802L, "13800000094", Instant.now().plusSeconds(59));
        when(checkout.checkApprovalQuote(eq(CREDIT), eq("short"))).thenReturn(expiring);
        assertThatThrownBy(() -> service.send(CREDIT, "short")).isInstanceOf(BizException.class)
                .hasMessageContaining("重新预结算");
        assertThat(messages).isEmpty();
        assertThat(tokens.hasKey("rigour:mall:trade:approval:buyer:" + digest("QA-SHORT"))).isFalse();

        String ticket = UUID.randomUUID().toString();
        var sent = service.send(CREDIT, ticket);
        String code = messages.get(sent.challengeNo());
        var grant = service.verify(CREDIT, ticket, sent.challengeNo(), code);
        var hash = digest(grant.approvalToken());
        // 使用真实签发记录。只在测试事务持有的 MySQL 会话推进时间，跨过边界时不依赖宿主机和容器时钟同步。
        var ticketHash = digest(ticket);
        long deadline = ChronoUnit.MICROS.between(Instant.EPOCH, grant.expiresAt());
        atDatabaseMicros(deadline - 1, () -> {
            assertThat(service.send(CREDIT, ticket).challengeNo()).isEqualTo(sent.challengeNo());
            approvals.requireVerified("QA-SHORT", "QA-CLUB", "13800000094", ticketHash, hash);
        });
        for (long micros : List.of(deadline, deadline + 1)) {
            atDatabaseMicros(micros, () -> {
                assertThatThrownBy(() -> service.verify(CREDIT, ticket, sent.challengeNo(), code))
                        .isInstanceOfSatisfying(BizException.class,
                                e -> assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_CODE_INVALID));
                assertThatThrownBy(() -> service.send(CREDIT, ticket))
                        .isInstanceOfSatisfying(BizException.class,
                                e -> assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_EXPIRED));
                assertThatThrownBy(() -> approvals.requireVerified("QA-SHORT", "QA-CLUB", "13800000094",
                        ticketHash, hash)).isInstanceOfSatisfying(BizException.class,
                                e -> assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_SCOPE_MISMATCH));
            });
        }
        String scope = digest(ticketHash + ":QA-SHORT:QA-CLUB:13800000094");
        String prefix = "rigour:mall:trade:approval:";
        // 仅模拟测试容器的核验材料丢失和冷却结束，不制作验证码或审批凭据。
        assertThat(tokens.delete(prefix + "key:" + scope + ":" + sent.challengeNo())).isTrue();
        assertThatThrownBy(() -> service.send(CREDIT, ticket)).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_EXPIRED));
        assertThat(tokens.delete(prefix + "send:" + scope)).isTrue();
        when(checkout.checkApprovalQuote(eq(CREDIT), eq(ticket))).thenReturn(new ApprovalQuote(
                "QA-SHORT", "QA-CLUB", 802L, "13800000094", Instant.now().plusSeconds(20)));
        assertThatThrownBy(() -> service.send(CREDIT, ticket)).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.reason()).isEqualTo(TradeError.QUOTE_LIFETIME_TOO_SHORT));
        assertThat(tokens.opsForValue().get(prefix + "buyer:" + digest("QA-SHORT"))).isEqualTo("1");
        assertThat(messages).hasSize(1);
    }

    @Test
    void applicationDeadlineAlsoBlocksRecoveryAndVerificationWhenDatabaseLags() throws Exception {
        // 只在当前调用线程移动应用端读到的 UTC 时间。数据库、缓存和报价仍有效。
        stub("QA-APP-CLOCK", "13800000086");
        String ticket = UUID.randomUUID().toString();
        var sent = service.send(CREDIT, ticket);
        var code = messages.get(sent.challengeNo());
        var grant = service.verify(CREDIT, ticket, sent.challengeNo(), code);
        var next = UUID.randomUUID().toString();
        var pending = service.send(CREDIT, next);
        var cutoff = LocalDateTime.ofInstant(pending.expiresAt(), ZoneOffset.UTC);
        var scope = digest(ticket);
        var hash = digest(grant.approvalToken());
        try (var time = org.mockito.Mockito.mockStatic(LocalDateTime.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            time.when(() -> LocalDateTime.now(ZoneOffset.UTC)).thenReturn(cutoff);
            assertThatThrownBy(() -> service.verify(CREDIT, next, pending.challengeNo(), messages.get(pending.challengeNo())))
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_EXPIRED));
            assertThatThrownBy(() -> service.verify(CREDIT, ticket, sent.challengeNo(), code))
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_EXPIRED));
            assertThatThrownBy(() -> approvals.requireVerified("QA-APP-CLOCK", "QA-CLUB", "13800000086", scope, hash))
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_SCOPE_MISMATCH));
            assertThatThrownBy(() -> service.send(CREDIT, next)).isInstanceOfSatisfying(BizException.class,
                    e -> assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_EXPIRED));
        }
        assertThat(jdbc.queryForObject("SELECT status FROM trade_club_order_verification WHERE challenge_no=?",
                String.class, pending.challengeNo())).isEqualTo("PENDING");
        assertThat(messages).hasSize(2);
    }

    @Test
    void clockRollbackKeepsTheOriginalGrantButNeverAuthorizesBeforeItsVerification() throws Exception {
        stub("QA-ROLLBACK", "13800000083");
        String ticket = UUID.randomUUID().toString();
        var sent = service.send(CREDIT, ticket);
        String code = messages.get(sent.challengeNo());
        var grant = service.verify(CREDIT, ticket, sent.challengeNo(), code);
        String hash = digest(grant.approvalToken());
        String ticketHash = digest(ticket);
        long verified = jdbc.queryForObject("""
                SELECT TIMESTAMPDIFF(MICROSECOND, '1970-01-01 00:00:00', verified_at)
                FROM trade_club_order_verification WHERE approval_token_hash = ?
                """, Long.class, hash);
        Runnable check = () -> approvals.requireVerified("QA-ROLLBACK", "QA-CLUB", "13800000083", ticketHash, hash);
        atDatabaseMicros(verified - 1_361_280, () -> {
            assertThatThrownBy(check::run).isInstanceOfSatisfying(BizException.class, e -> {
                assertThat(e.httpStatus()).isEqualTo(409);
                assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_TIME_PENDING);
            });
            assertThatThrownBy(() -> approvals.requireVerified("QA-ROLLBACK", "QA-CLUB", "13800000084",
                    ticketHash, hash)).isInstanceOfSatisfying(BizException.class,
                            e -> assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_SCOPE_MISMATCH));
        });
        atDatabaseMicros(verified, check);
        atDatabaseMicros(ChronoUnit.MICROS.between(Instant.EPOCH, grant.expiresAt()), () ->
                assertThatThrownBy(check::run).isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_SCOPE_MISMATCH)));
        assertThat(messages).hasSize(1);
    }

    private void atDatabaseMicros(long micros, Runnable assertions) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            status.setRollbackOnly();
            try {
                jdbc.execute("SET SESSION timestamp = " + BigDecimal.valueOf(micros, 6).toPlainString());
                assertThat(jdbc.queryForObject("""
                        SELECT TIMESTAMPDIFF(MICROSECOND, '1970-01-01 00:00:00', UTC_TIMESTAMP(6))
                        """, Long.class)).isEqualTo(micros);
                assertions.run();
            } finally {
                jdbc.execute("SET SESSION timestamp = DEFAULT");
            }
        });
    }

    @Test
    void limitsBothBuyerAndPhoneAcrossDifferentQuotes() {
        for (int i = 0; i < 3; i++) {
            stub("QA-LIMIT-" + i, "13800000093");
            int sends = i < 2 ? 5 : 2;
            for (int j = 0; j < sends; j++) {
                service.send(CREDIT, UUID.randomUUID().toString());
            }
            assertLimitAndReplay(UUID.randomUUID().toString());
        }
        assertThat(messages).hasSize(12);
    }

    private void assertLimitAndReplay(String ticket) {
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(() -> service.send(CREDIT, ticket)).isInstanceOfSatisfying(BizException.class, e -> {
                assertThat(e.httpStatus()).isEqualTo(429);
                assertThat(e.reason()).isEqualTo(TradeError.APPROVAL_SMS_FREQUENT);
                assertThat(e.getMessage()).contains("发送过于频繁").doesNotContain("查看短信");
            });
        }
    }

    private static String digest(String input) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
    }
}
