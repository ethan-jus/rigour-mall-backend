package com.rigour.mall.usecase.trade.checkout;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.rigour.mall.customer.api.ClubDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.trade.api.TradeError;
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
import java.util.Locale;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.data.redis.connection.ExpirationOptions;
import org.springframework.data.redis.core.ExpireChanges.ExpiryChangeState;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.types.Expiration;
import org.springframework.stereotype.Service;

/** 仅俱乐部账期订单使用的负责人验证。授权只能用于这份报价，不构成手写签名或订单。 */
@Service
public final class MiniOrderApprovals {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PREFIX = "rigour:mall:trade:approval:";
    private static final Duration RESEND = Duration.ofMinutes(1);
    private static final Duration ATTEMPT_WINDOW = Duration.ofMinutes(30);
    private static final ExpirationOptions IF_PERSISTENT = ExpirationOptions.builder().nx().build();
    private final MiniCheckout checkout;
    private final ClubDirectory clubs;
    private final TradeOrderApprovals approvals;
    private final ApprovalChannel sms;
    private final StringRedisTemplate redis;
    private final int codeLength;

    MiniOrderApprovals(MiniCheckout checkout, TradeOrderApprovals approvals, ApprovalChannel sms,
                       StringRedisTemplate redis, ClubDirectory clubs) {
        this.clubs = clubs;
        this.checkout = checkout;
        this.approvals = approvals;
        this.sms = sms;
        this.redis = redis;
        this.codeLength = sms.codeLength();
    }

    public record OrderApprovalChallenge(
            @Schema(description = "本次验证编号，重发成功后请替换旧编号") String challengeNo,
            @Schema(description = "俱乐部负责人脱敏手机号") String maskedPhone,
            @Schema(description = "本次收码负责人姓名，与当前俱乐部及接收号码均匹配时返回，资料不完整时为空") String ownerName,
            @Schema(description = "验证截止时刻，取短信和预结算有效期中较早者") Instant expiresAt,
            @Schema(description = "同一报价距可再次发送的剩余秒数") int resendAfterSeconds,
            @Schema(description = "应输入的验证码位数，请保留前导零") int codeLength) {
        @Override
        public String toString() {
            return "OrderApprovalChallenge[expiresAt=" + expiresAt + "]";
        }
    }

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
            throw TradeError.APPROVAL_SMS_UNAVAILABLE.exception();
        }
        // 仅使用报价已复核的主体，不接受客户端传入负责人。展示资料读取在发送前完成。
        var ownerName = displayOwner(quote);
        var scope = new Scope(quote.userNo(), quote.clubCode(), quote.ownerPhone(), QuoteTickets.hash(quoteToken));
        var cooldown = PREFIX + "send:" + fingerprint(scope);
        // 响应丢失或连点时返回已有挑战，不能再发第二条短信。换报价仍受会员、号码两种总量限制。
        String cached = redis.opsForValue().get(cooldown);
        if (cached != null) {
            if ("sending".equals(cached)) throw sending(); // 滚动升级期间仍有上一版的发送占位。
            if (cached.startsWith("sending:")) {
                String limit = redis.opsForValue().get(PREFIX + "limited:" + cached);
                if (TradeError.APPROVAL_SMS_DAILY_LIMIT.number().equals(limit)) {
                    throw TradeError.APPROVAL_SMS_DAILY_LIMIT.exception();
                }
                if (limit != null) {
                    throw TradeError.APPROVAL_SMS_FREQUENT.exception();
                }
                throw sending();
            }
            Instant expiry = approvals.activeUntil(scope, cached).toInstant(ZoneOffset.UTC);
            // 冷却记录不能证明挑战仍可核验。失去核验材料或已到期时不回放，也不额外发短信。
            if (!Instant.now().isBefore(expiry) || !Boolean.TRUE.equals(redis.hasKey(secretKey(scope, cached)))) {
                throw TradeError.APPROVAL_EXPIRED.exception();
            }
            return challenge(phone, ownerName, cached, expiry, Math.max(1, redis.getExpire(cooldown).intValue()));
        }
        // 报价时间不足时不占用发送名额，冷却期内仍可恢复之前已签发的挑战。
        var validity = sms.validity(Instant.now(), quote.expiresAt());
        String reservation = "sending:" + UUID.randomUUID();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(cooldown, reservation, RESEND))) {
            throw sending();
        }
        if (count("buyer:" + QuoteTickets.hash(quote.userNo()), Duration.ofMinutes(5)) > 5
                || count("phone:" + QuoteTickets.hash(phone), Duration.ofHours(1)) > 12) {
            // 只为本次占位记录未投递原因。即使限流判断迟到，也不会覆盖下一次挑战或重置冷却时间。
            redis.opsForValue().set(PREFIX + "limited:" + reservation, "1", RESEND);
            throw TradeError.APPROVAL_SMS_FREQUENT.exception();
        }
        String challengeNo = UUID.randomUUID().toString().replace("-", "");
        String code = String.format(Locale.ROOT, "%0" + codeLength + "d", RANDOM.nextInt((int) Math.pow(10, codeLength)));
        Instant expiry = validity.expiresAt();

        // 每份挑战独立密钥仅保留至验证到期。数据库仅存加密摘要，短信调用绝不放入数据库事务。
        byte[] key = new byte[32];
        RANDOM.nextBytes(key);
        try {
            sms.send(phone, challengeNo, code, validity);
        } catch (BizException failure) {
            // 仅为当前发送占位保留明确拒绝原因，不延长冷却，也不推测渠道何时重置日限额。
            if (failure.reason() == TradeError.APPROVAL_SMS_DAILY_LIMIT) {
                redis.opsForValue().set(PREFIX + "limited:" + reservation, failure.reason().number(), RESEND);
            }
            throw failure;
        }
        Duration remaining = Duration.between(Instant.now(), expiry);
        if (remaining.toMillis() < 1) {
            throw TradeError.QUOTE_EXPIRED.exception();
        }
        redis.opsForValue().set(secretKey(scope, challengeNo), Base64.getEncoder().encodeToString(key), remaining);
        approvals.sent(scope, challengeNo, QuoteTickets.hash(proof(key, "code", code)),
                LocalDateTime.ofInstant(expiry, ZoneOffset.UTC));
        redis.opsForValue().set(cooldown, challengeNo, RESEND);
        return challenge(phone, ownerName, challengeNo, expiry, (int) RESEND.toSeconds());
    }

    public OrderApprovalGrant verify(OrderIntention intent, String quoteToken, String challengeNo, String code) {
        var quote = checkout.checkApprovalQuote(intent, quoteToken);
        mobile(quote);
        var scope = new Scope(quote.userNo(), quote.clubCode(), quote.ownerPhone(), QuoteTickets.hash(quoteToken));
        var secret = redis.opsForValue().get(secretKey(scope, challengeNo));
        if (secret == null) {
            throw TradeError.APPROVAL_EXPIRED.exception();
        }
        if (count("attempts:" + challengeNo, ATTEMPT_WINDOW) > 5) {
            throw TradeError.APPROVAL_ATTEMPTS_EXCEEDED.exception();
        }
        // 响应丢失时可用同一挑战和正确验证码恢复原凭证。签发与验证用不同域，重放不得换发凭证。
        var key = Base64.getDecoder().decode(secret);
        String token = proof(key, "grant", code);
        var expiry = approvals.verify(scope, challengeNo, QuoteTickets.hash(proof(key, "code", code)), QuoteTickets.hash(token));
        return new OrderApprovalGrant(token, expiry.toInstant(ZoneOffset.UTC));
    }

    private static BizException sending() {
        return TradeError.APPROVAL_SMS_PENDING.exception();
    }

    private static String mobile(ApprovalQuote quote) {
        if (quote == null || quote.clubCode() == null) {
            throw TradeError.PERSONAL_APPROVAL_FORBIDDEN.exception();
        }
        String phone = quote.ownerPhone() == null ? "" : quote.ownerPhone().replaceFirst("^(?:\\+86|0086|86)", "");
        if (!phone.matches("1[3-9][0-9]{9}")) {
            throw TradeError.APPROVER_PHONE_INVALID.exception();
        }
        return phone;
    }

    private String displayOwner(ApprovalQuote quote) {
        ClubDirectory.ClubItem club;
        try {
            club = clubs.profile(quote.clubId());
        } catch (BizException ex) {
            // 报价复核后俱乐部被删除时，沿用采购主体校验的错误，不发送短信或占用发送额度。
            if (ex.errorCode() == ErrorCode.NOT_FOUND) throw TradeError.CLUB_INVISIBLE.exception();
            throw ex;
        }
        if (club == null || club.id() != quote.clubId() || !quote.clubCode().equals(club.clubCode())
                || !quote.ownerPhone().equals(club.ownerPhone()) || club.ownerName() == null || club.ownerName().isBlank()) {
            return null;
        }
        return club.ownerName().strip();
    }

    private OrderApprovalChallenge challenge(String phone, String ownerName, String challengeNo, Instant expiry, int seconds) {
        var masked = phone.substring(0, 3) + "****" + phone.substring(7);
        return new OrderApprovalChallenge(challengeNo, masked, ownerName, expiry, seconds, codeLength);
    }

    private long count(String key, Duration window) {
        // INCR 原子分配次数。只给没有过期时间的计数器设置窗口，重试不延长窗口。
        // 两条命令之间若进程中断，下次也会补齐过期时间，未确认限次成功前不发送、不授权。
        String counter = PREFIX + key;
        Long count = redis.opsForValue().increment(counter);
        var expiry = redis.expire(counter, Expiration.from(window), IF_PERSISTENT);
        if (count == null || (expiry != ExpiryChangeState.OK && expiry != ExpiryChangeState.CONDITION_NOT_MET)) {
            return Long.MAX_VALUE;
        }
        return count;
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
