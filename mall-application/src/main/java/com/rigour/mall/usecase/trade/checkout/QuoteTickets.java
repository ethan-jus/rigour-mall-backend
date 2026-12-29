package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.TradeError;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Redis 仅保存每份报价独立的短期密钥和摘要，避免在客户端暴露地址或会员信息。 */
@Component
final class QuoteTickets {
    private static final Duration CASH_TTL = Duration.ofMinutes(10);
    private static final Duration CREDIT_TTL = Duration.ofMinutes(15);
    private static final String PREFIX = "rigour:mall:trade:quote:";
    private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}\\.[A-Za-z0-9_-]{43}");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();
    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    QuoteTickets(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    /** 账期预览的到期日与报价日绑定，跨北京自然日须重新报价，现金保持原时长。 */
    static Instant expiresAt(Instant issuedAt, Instant quotedAt, boolean credit) {
        Instant expiry = issuedAt.truncatedTo(ChronoUnit.SECONDS).plus(credit ? CREDIT_TTL : CASH_TTL);
        if (!credit) return expiry;
        var beijing = ZoneId.of("Asia/Shanghai");
        var midnight = quotedAt.atZone(beijing).toLocalDate().plusDays(1).atStartOfDay(beijing).toInstant();
        if (!issuedAt.isBefore(midnight)) throw changed();
        return expiry.isBefore(midnight) ? expiry : midnight;
    }

    QuoteTicket issue(OrderIntention intent, CheckoutFacts facts, Instant quotedAt, Long orderId,
                      String agreementDigest, String selectedRevision) {
        String nonce = randomValue();
        String key = randomValue();
        Instant expiry = expiresAt(Instant.now(), quotedAt, facts.credit() != null);
        String gift = facts.pricing().selected() == null ? "" : facts.pricing().selected().ruleNo();
        String terms = terms(facts, false);
        // 只在服务端保存签署编号与正文摘要，随报价一起验签，禁止客户端指定订单编号。
        String bound = orderId == null ? terms : terms + "." + orderId + "." + agreementDigest;
        // 版本摘要与成交条件一起签名。沿用原顺序解析合同信息，立即购买的凭据格式不变。
        if (selectedRevision != null) bound = selectedRevision + "~" + bound;
        String state = expiry.getEpochSecond() + ":" + digest(intent) + ":" + bound + ":" + gift;
        String token = nonce + "." + sign(key, nonce, state);
        var remaining = Duration.between(Instant.now(), expiry);
        if (remaining.toMillis() <= 0) throw changed();
        redis.opsForValue().set(PREFIX + nonce, key + ":" + state, remaining);
        return new QuoteTicket(token, expiry, gift.isEmpty() ? null : gift, terms, orderId, agreementDigest, selectedRevision);
    }

    QuoteTicket read(String token, OrderIntention intent) {
        if (!FORMAT.matcher(token).matches()) {
            throw changed();
        }
        String nonce = token.substring(0, 43);
        String value = redis.opsForValue().get(PREFIX + nonce);
        if (value == null || value.length() < 45 || value.charAt(43) != ':') {
            throw changed();
        }
        String state = value.substring(44);
        String expected = sign(value.substring(0, 43), nonce, state);
        if (!MessageDigest.isEqual(bytes(expected), bytes(token.substring(44)))) {
            throw changed();
        }
        String[] parts = state.split(":", 4);
        Instant expiry = Instant.ofEpochSecond(Long.parseLong(parts[0]));
        if (!Instant.now().isBefore(expiry)) {
            throw changed();
        }
        if (!digest(intent).equals(parts[1])) {
            throw TradeError.QUOTE_SCOPE_MISMATCH.exception();
        }
        String[] scope = parts[2].split("~", 2);
        String[] bound = scope[scope.length - 1].split("[.]", 3);
        return new QuoteTicket(token, expiry, parts[3].isEmpty() ? null : parts[3], bound[0],
                bound.length == 3 ? Long.valueOf(bound[1]) : null, bound.length == 3 ? bound[2] : null,
                scope.length == 2 ? scope[0] : null);
    }

    void verify(QuoteTicket ticket, CheckoutFacts current) {
        // 发布前签发、尚在原有效期内的报价仍可按原版完整摘要校验。
        if (!Instant.now().isBefore(ticket.expiresAt()) || (!ticket.termsHash().equals(terms(current, false))
                && !ticket.termsHash().equals(terms(current, true)))) {
            throw changed();
        }
    }

    // 剩余额度在下单时锁定后单独判断。未选择的促销变化不改变本次已确认的成交条件。
    private String terms(CheckoutFacts facts, boolean legacy) {
        var credit = facts.credit();
        var pricing = facts.pricing();
        // 首次试算须绑定默认上限，即使合同正文未引用额度变量也不能沿用旧报价。
        Object term = credit == null ? null : new Object[]{credit.accountId(), credit.termCode(),
                credit.termVersion(), credit.termName(), credit.days()};
        if (credit != null && credit.firstUse()) term = new Object[]{term, credit.creditLimit()};
        return digest(facts.buyer(), facts.club(), facts.address(),
                legacy ? pricing.items() : commercialLines(pricing.items()),
                legacy ? pricing.gifts() : commercialLines(pricing.gifts()), pricing.selected(),
                pricing.goods(), pricing.rate(), pricing.discount(), pricing.freight(), pricing.payable(), facts.policy(),
                term, facts.template());
    }

    // 仓库由服务端在提交时复核。仅排除仓码，保留商品、赠品、成交金额与版本的完整校验。
    private ArrayNode commercialLines(java.util.List<?> lines) {
        ArrayNode rows = json.valueToTree(lines);
        for (var row : rows) ((ObjectNode) row).remove("defaultWarehouseCode");
        return rows;
    }

    String digest(Object... fields) {
        return sha256(json.writeValueAsBytes(fields));
    }

    static String hash(String token) {
        return sha256(bytes(token));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String randomValue() {
        byte[] value = new byte[32];
        RANDOM.nextBytes(value);
        return BASE64.encodeToString(value);
    }

    private static String sign(String key, String nonce, String state) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(Base64.getUrlDecoder().decode(key), "HmacSHA256"));
            return BASE64.encodeToString(mac.doFinal(bytes(nonce + ":" + state)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static BizException changed() {
        return TradeError.QUOTE_CHANGED.exception();
    }
}
