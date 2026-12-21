package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.integration.sms.OrderApprovalSms;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderApprovals;
import com.rigour.mall.usecase.trade.checkout.ApprovalQuote;
import com.rigour.mall.usecase.trade.checkout.MiniCheckout;
import com.rigour.mall.usecase.trade.checkout.MiniOrderApprovals;
import com.rigour.mall.usecase.trade.checkout.OrderIntention;
import com.rigour.mall.usecase.trade.checkout.PurchaseLine;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 只模拟预结算复核和短信通道，实际使用 MySQL 与 Redis，绝不对外发送。 */
class MiniOrderApprovalWorkflowTest extends AdminHttpTestSupport {
    private static final String OWNER = "13800000091";
    private static final OrderIntention CASH = new OrderIntention(801L, 802L, 803L, OrderSettlementMode.CASH,
            null, null, List.of(new PurchaseLine("QA-OFFER", "QA-SKU", 1)));
    @MockitoBean MiniCheckout checkout;
    @MockitoBean OrderApprovalSms sms;
    @Autowired MiniOrderApprovals service;
    @Autowired TradeOrderApprovals approvals;
    @Autowired StringRedisTemplate tokens;
    private Instant expiry;
    private final Map<String, String> messages = new HashMap<>();

    private void stub(String buyer, String phone) {
        // 报价应从业务场景开始时生效。容器启动时间不计入报价剩余时长，否则冷启动超过 20 秒会少报一分钟。
        expiry = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(500);
        when(checkout.checkApprovalQuote(eq(CASH), any())).thenReturn(new ApprovalQuote(buyer, "QA-CLUB", phone, expiry));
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

    @Test
    void verifiesOnceWithRetryAndInvalidatesOldChallengeOnResend() throws Exception {
        stub("QA-BUYER", OWNER);
        String ticket = UUID.randomUUID().toString();
        var first = service.send(CASH, ticket);
        assertThat(first.maskedPhone()).isEqualTo("138****0091");
        assertThat(first.codeLength()).isEqualTo(6);
        assertThat(first.expiresAt()).isBefore(expiry).isAfter(expiry.minusSeconds(60));
        var cached = service.send(CASH, ticket);
        assertThat(cached.challengeNo()).isEqualTo(first.challengeNo());
        assertThat(cached.expiresAt()).isEqualTo(first.expiresAt());
        assertThat(messages).hasSize(1);
        String code = messages.get(first.challengeNo());
        assertThat(code).matches("[0-9]{6}");
        var wrong = code.startsWith("0") ? "1" + code.substring(1) : "0" + code.substring(1);
        assertThatThrownBy(() -> service.verify(CASH, ticket, first.challengeNo(), wrong))
                .isInstanceOf(BizException.class).hasMessageContaining("验证码错误");
        assertThatThrownBy(() -> service.verify(CASH, "other-quote", first.challengeNo(), code))
                .isInstanceOf(BizException.class).hasMessageContaining("失效");

        var grant = service.verify(CASH, ticket, first.challengeNo(), code);
        assertThat(grant.expiresAt()).isEqualTo(first.expiresAt());
        assertThat(grant).isEqualTo(service.verify(CASH, ticket, first.challengeNo(), code));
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
        var second = service.send(CASH, ticket);
        assertThat(second.challengeNo()).isNotEqualTo(first.challengeNo());
        assertThatThrownBy(() -> service.verify(CASH, ticket, first.challengeNo(), code)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> approvals.requireVerified("QA-BUYER", "QA-CLUB", OWNER, quoteHash, approvalHash))
                .isInstanceOf(BizException.class);
        String secondCode = messages.get(second.challengeNo());
        String incorrect = secondCode.startsWith("0") ? "1" + secondCode.substring(1) : "0" + secondCode.substring(1);
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.verify(CASH, ticket, second.challengeNo(), incorrect))
                    .isInstanceOf(BizException.class).hasMessageContaining("验证码错误");
        }
        assertThatThrownBy(() -> service.verify(CASH, ticket, second.challengeNo(), secondCode))
                .isInstanceOf(BizException.class).hasMessageContaining("尝试次数");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order", Long.class)).isZero();
    }

    @Test
    void missingConfigurationOrRejectedReceiptDoesNotIssueValidChallenge() {
        stub("QA-OTHER", "13800000092");
        when(sms.ready()).thenReturn(false);
        assertThatThrownBy(() -> service.send(CASH, "disabled")).isInstanceOf(BizException.class)
                .hasMessageContaining("暂未开通");
        when(sms.ready()).thenReturn(true);
        doThrow(new BizException(ErrorCode.ORDER_SMS_UPSTREAM_FAILURE, "短信发送未确认")).when(sms).send(any(), any(), any(), any());
        assertThatThrownBy(() -> service.send(CASH, "failed")).isInstanceOf(BizException.class).hasMessageContaining("未确认");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_club_order_verification WHERE buyer_no='QA-OTHER'",
                Long.class)).isZero();
    }

    @Test
    void rejectedResendKeepsPreviousAuthorizationAndDoesNotRetryAutomatically() throws Exception {
        String owner = "13800000095";
        stub("QA-RETRY", owner);
        String ticket = UUID.randomUUID().toString();
        var first = service.send(CASH, ticket);
        var grant = service.verify(CASH, ticket, first.challengeNo(), messages.get(first.challengeNo()));
        var quoteHash = digest(ticket);
        tokens.delete("rigour:mall:trade:approval:send:" + digest(quoteHash + ":QA-RETRY:QA-CLUB:" + owner));
        doThrow(new BizException(ErrorCode.ORDER_SMS_UPSTREAM_FAILURE, "短信发送未确认"))
                .when(sms).send(any(), any(), any(), any());
        assertThatThrownBy(() -> service.send(CASH, ticket)).isInstanceOf(BizException.class).hasMessageContaining("未确认");
        assertThatThrownBy(() -> service.send(CASH, ticket)).isInstanceOf(BizException.class).hasMessageContaining("已请求");
        org.mockito.Mockito.verify(sms, org.mockito.Mockito.times(2)).send(any(), any(), any(), any());
        approvals.requireVerified("QA-RETRY", "QA-CLUB", owner, quoteHash, digest(grant.approvalToken()));
    }

    @Test
    void shortQuoteDoesNotSendOrChargeQuotaAndExpiredApprovalCannotUseRemainingQuoteTime() throws Exception {
        stub("QA-SHORT", "13800000094");
        var expiring = new ApprovalQuote("QA-SHORT", "QA-CLUB", "13800000094", Instant.now().plusSeconds(59));
        when(checkout.checkApprovalQuote(eq(CASH), eq("short"))).thenReturn(expiring);
        assertThatThrownBy(() -> service.send(CASH, "short")).isInstanceOf(BizException.class)
                .hasMessageContaining("重新预结算");
        assertThat(messages).isEmpty();
        assertThat(tokens.hasKey("rigour:mall:trade:approval:buyer:" + digest("QA-SHORT"))).isFalse();

        String ticket = UUID.randomUUID().toString();
        var sent = service.send(CASH, ticket);
        String code = messages.get(sent.challengeNo());
        var grant = service.verify(CASH, ticket, sent.challengeNo(), code);
        var hash = digest(grant.approvalToken());
        jdbc.update("UPDATE trade_club_order_verification SET expires_at=UTC_TIMESTAMP(6) WHERE challenge_no=?",
                sent.challengeNo());
        assertThatThrownBy(() -> service.verify(CASH, ticket, sent.challengeNo(), code)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.send(CASH, ticket)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> approvals.requireVerified("QA-SHORT", "QA-CLUB", "13800000094", digest(ticket), hash))
                .isInstanceOf(BizException.class);
        assertThat(messages).hasSize(1);
    }

    @Test
    void limitsBothBuyerAndPhoneAcrossDifferentQuotes() {
        for (int i = 0; i < 3; i++) {
            stub("QA-LIMIT-" + i, "13800000093");
            int sends = i < 2 ? 5 : 2;
            for (int j = 0; j < sends; j++) {
                service.send(CASH, UUID.randomUUID().toString());
            }
            assertThatThrownBy(() -> service.send(CASH, UUID.randomUUID().toString())).isInstanceOf(BizException.class)
                    .hasMessageContaining("过于频繁");
        }
        assertThat(messages).hasSize(12);
    }

    private static String digest(String input) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
    }
}
