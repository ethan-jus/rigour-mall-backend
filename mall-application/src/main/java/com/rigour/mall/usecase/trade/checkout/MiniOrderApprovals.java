package com.rigour.mall.usecase.trade.checkout;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.trade.api.TradeOrderApprovals;
import com.rigour.mall.trade.api.TradeOrderApprovals.Scope;
import io.swagger.v3.oas.annotations.media.Schema;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

/** 俱乐部现金和账期共用的负责人验证。授权只能用于这份报价，不构成手写签名或订单。 */
@Service
public final class MiniOrderApprovals {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PREFIX = "rigour:mall:trade:approval:";
    private static final Duration RESEND = Duration.ofMinutes(1);
    private static final Duration ATTEMPT_WINDOW = Duration.ofMinutes(30);
    private static final DefaultRedisScript<Long> COUNT = new DefaultRedisScript<>("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
            return count
            """, Long.class);
    private final MiniCheckout checkout;
    private final TradeOrderApprovals approvals;
    private final ApprovalChannel sms;
    private final StringRedisTemplate redis;
    private final int codeLength;

    MiniOrderApprovals(MiniCheckout checkout, TradeOrderApprovals approvals, ApprovalChannel sms,
                       StringRedisTemplate redis) {
        this.checkout = checkout;
        this.approvals = approvals;
        this.sms = sms;
        this.redis = redis;
        this.codeLength = sms.codeLength();
    }

    public record OrderApprovalChallenge(
            @Schema(description = "本次验证编号，重发成功后请替换旧编号") String challengeNo,
            @Schema(description = "俱乐部负责人脱敏手机号") String maskedPhone,
            @Schema(description = "验证截止时刻，取短信和预结算有效期中较早者") Instant expiresAt,
            @Schema(description = "同一报价距可再次发送的剩余秒数") int resendAfterSeconds,
            @Schema(description = "应输入的验证码位数，请保留前导零") int codeLength) {}

    public record OrderApprovalGrant(
            @Schema(description = "订单授权凭证，与当前会员、负责人、俱乐部和报价绑定，建单时单次使用") String approvalToken,
            @Schema(description = "授权截止时刻，验证和重试均不延长有效期") Instant expiresAt) {
        @Override
        public String toString() {
            return "OrderApprovalGrant[expiresAt=" + expiresAt + "]";
        }
    }

    /** 配置完整性检查，不能当作网关可用性探测结果。 */
    public boolean ready() {
        return sms.ready();
    }

    public OrderApprovalChallenge send(OrderIntention intent, String quoteToken) {
        var quote = checkout.checkApprovalQuote(intent, quoteToken);
        String phone = mobile(quote);
        if (!ready()) {
            throw new BizException(ErrorCode.ORDER_SMS_UNAVAILABLE, "负责人短信验证暂未开通，请联系管理员");
        }
        var scope = new Scope(quote.userNo(), quote.clubCode(), quote.ownerPhone(), QuoteTickets.hash(quoteToken));
        var cooldown = PREFIX + "send:" + fingerprint(scope);
        // 响应丢失或连点时返回已有挑战，不能再发第二条短信。换报价仍受会员、号码两种总量限制。
        String cached = redis.opsForValue().get(cooldown);
        if (cached != null) {
            if ("sending".equals(cached)) throw sending();
            Instant expiry = approvals.activeUntil(scope, cached).toInstant(ZoneOffset.UTC);
            return challenge(phone, cached, expiry, Math.max(1, redis.getExpire(cooldown).intValue()));
        }
        // 报价时间不足时不占用发送名额，冷却期内仍可恢复之前已签发的挑战。
        var validity = sms.validity(Instant.now(), quote.expiresAt());
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(cooldown, "sending", RESEND))) {
            throw sending();
        }
        if (count("buyer:" + QuoteTickets.hash(quote.userNo()), Duration.ofMinutes(5)) > 5
                || count("phone:" + QuoteTickets.hash(phone), Duration.ofHours(1)) > 12) {
            throw new BizException(ErrorCode.RATE_LIMITED, "验证码发送过于频繁，请稍后重试");
        }
        String challengeNo = UUID.randomUUID().toString().replace("-", "");
        String code = String.format(Locale.ROOT, "%0" + codeLength + "d", RANDOM.nextInt((int) Math.pow(10, codeLength)));
        Instant expiry = validity.expiresAt();

        // 每份挑战独立密钥仅保留至验证到期。数据库仅存加密摘要，短信调用绝不放入数据库事务。
        byte[] key = new byte[32];
        RANDOM.nextBytes(key);
        sms.send(phone, challengeNo, code, validity);
        Duration remaining = Duration.between(Instant.now(), expiry);
        if (remaining.toMillis() < 1) {
            throw new BizException(ErrorCode.QUOTE_CHANGED, "报价已过期，请重新确认订单");
        }
        redis.opsForValue().set(secretKey(scope, challengeNo), Base64.getEncoder().encodeToString(key), remaining);
        approvals.sent(scope, challengeNo, QuoteTickets.hash(proof(key, "code", code)),
                LocalDateTime.ofInstant(expiry, ZoneOffset.UTC));
        redis.opsForValue().set(cooldown, challengeNo, RESEND);
        return challenge(phone, challengeNo, expiry, (int) RESEND.toSeconds());
    }

    public OrderApprovalGrant verify(OrderIntention intent, String quoteToken, String challengeNo, String code) {
        var quote = checkout.checkApprovalQuote(intent, quoteToken);
        mobile(quote);
        var scope = new Scope(quote.userNo(), quote.clubCode(), quote.ownerPhone(), QuoteTickets.hash(quoteToken));
        var secret = redis.opsForValue().get(secretKey(scope, challengeNo));
        if (secret == null) {
            throw new BizException(ErrorCode.ORDER_APPROVAL_TOKEN_INVALID, "本次验证已失效，请重新获取验证码");
        }
        if (count("attempts:" + challengeNo, ATTEMPT_WINDOW) > 5) {
            throw new BizException(ErrorCode.RATE_LIMITED, "验证码尝试次数已达上限，请在倒计时结束后重新发送");
        }
        // 响应丢失时可用同一挑战和正确验证码恢复原凭证。签发与验证用不同域，重放不得换发凭证。
        var key = Base64.getDecoder().decode(secret);
        String token = proof(key, "grant", code);
        var expiry = approvals.verify(scope, challengeNo, QuoteTickets.hash(proof(key, "code", code)), QuoteTickets.hash(token));
        return new OrderApprovalGrant(token, expiry.toInstant(ZoneOffset.UTC));
    }

    private static BizException sending() {
        return new BizException(ErrorCode.RATE_LIMITED, "验证码已请求，请稍后查看短信或重试");
    }

    private static String mobile(ApprovalQuote quote) {
        if (quote == null || quote.clubCode() == null) {
            throw BizException.forbidden("个人采购无需负责人验证");
        }
        String phone = quote.ownerPhone() == null ? "" : quote.ownerPhone().replaceFirst("^(?:\\+86|0086|86)", "");
        if (!phone.matches("1[3-9][0-9]{9}")) {
            throw BizException.stateConflict("俱乐部负责人手机号缺失或格式无效，请联系管理员");
        }
        return phone;
    }

    private OrderApprovalChallenge challenge(String phone, String challengeNo, Instant expiry, int seconds) {
        var masked = phone.substring(0, 3) + "****" + phone.substring(7);
        return new OrderApprovalChallenge(challengeNo, masked, expiry, seconds, codeLength);
    }

    private long count(String key, Duration window) {
        var count = redis.execute(COUNT, List.of(PREFIX + key), Long.toString(window.toSeconds()));
        return count == null ? Long.MAX_VALUE : count;
    }

    private static String fingerprint(Scope scope) {
        return QuoteTickets.hash(scope.quoteTokenHash() + ":" + scope.userNo() + ":" + scope.clubCode() + ":" + scope.ownerPhone());
    }

    private static String secretKey(Scope scope, String challengeNo) {
        return PREFIX + "key:" + fingerprint(scope) + ":" + challengeNo;
    }

    private static String proof(byte[] key, String purpose, String code) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal((purpose + ":" + code).getBytes(UTF_8)));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
