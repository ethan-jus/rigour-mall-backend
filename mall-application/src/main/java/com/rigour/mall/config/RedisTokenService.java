package com.rigour.mall.config;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 基于 Redis 的管理端 / 小程序端不透明 Bearer Token 托管服务。
 * 严格隔离两端的 Redis 命名空间，支持即时注销与凭据版本校验踢人。
 */
@Service
public class RedisTokenService {
    private static final String ADMIN_KEY_PREFIX = "rigour:mall:auth:admin:token:";
    private static final String MINI_KEY_PREFIX = "rigour:mall:auth:mini:token:";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern MINI_TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final Pattern MINI_SESSION_V1 = Pattern.compile("[1-9][0-9]{0,18}\\|[1-9][0-9]{0,18}");
    private static final Pattern MINI_SESSION_V2 =
            Pattern.compile("[1-9][0-9]{0,18}\\|[1-9][0-9]{0,18}\\|[A-Za-z0-9_-]{1,64}\\|[A-Za-z0-9_-]{1,128}");
    private static final Pattern APP_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern OPEN_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");

    public record AdminTokenSession(String username, long credentialVersion) {}

    /**
     * 小程序 Redis 会话保存会员主键、签发时的会员版本及当前微信身份绑定标识。
     *
     * @param userId 会员主键
     * @param userVersion 签发时读取的会员版本
     * @param appId 认证所用小程序 AppID，旧格式令牌为空
     * @param openId 认证所用微信 OpenID，旧格式令牌为空
     */
    public record MiniTokenSession(long userId, long userVersion, String appId, String openId) {
        public MiniTokenSession(long userId, long userVersion) {
            this(userId, userVersion, null, null);
        }
    }

    public record IssuedToken(String accessToken, String tokenType, long expiresInSeconds) {}

    private final StringRedisTemplate redis;
    private final Duration adminTtl;
    private final Duration miniTtl;

    public RedisTokenService(
            StringRedisTemplate redis,
            @Value("${mall.auth.admin-token-ttl-hours:12}") long adminTtlHours,
            @Value("${mall.auth.mini-token-ttl-days:7}") long miniTtlDays) {
        if (adminTtlHours <= 0 || miniTtlDays <= 0) {
            throw new IllegalArgumentException("令牌有效期必须大于零");
        }
        this.redis = redis;
        this.adminTtl = Duration.ofHours(adminTtlHours);
        this.miniTtl = Duration.ofDays(miniTtlDays);
    }

    /**
     * 签发管理端 Bearer Token，存入 Redis（值格式：username|credentialVersion）。
     */
    public IssuedToken issueAdminToken(String username, long credentialVersion) {
        String token = generateOpaqueToken();
        String payload = username + "|" + credentialVersion;
        redis.opsForValue().set(ADMIN_KEY_PREFIX + token, payload, adminTtl);
        return new IssuedToken(token, "Bearer", adminTtl.toSeconds());
    }

    /**
     * 解析并滑动续期管理端 Token；不存在或格式异常返回 null。
     */
    public AdminTokenSession resolveAdminToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String key = ADMIN_KEY_PREFIX + token;
        String payload = redis.opsForValue().get(key);
        if (payload == null) {
            return null;
        }
        int sep = payload.lastIndexOf('|');
        if (sep <= 0 || sep >= payload.length() - 1) {
            return null;
        }
        String username = payload.substring(0, sep);
        long credentialVersion;
        try {
            credentialVersion = Long.parseLong(payload.substring(sep + 1));
        } catch (NumberFormatException ex) {
            return null;
        }
        redis.expire(key, adminTtl);
        return new AdminTokenSession(username, credentialVersion);
    }

    public void revokeAdminToken(String token) {
        if (token != null && !token.isBlank()) {
            redis.delete(ADMIN_KEY_PREFIX + token);
        }
    }

    public String miniKeyPrefix() {
        return MINI_KEY_PREFIX;
    }

    /**
     * 签发会员小程序令牌，载荷包含会员版本与当前微信身份，供支付等业务确认绑定归属。
     */
    public IssuedToken issueMiniToken(long userId, long userVersion, String appId, String openId) {
        if (userId <= 0 || userVersion <= 0 || appId == null || !APP_ID.matcher(appId).matches()
                || openId == null || !OPEN_ID.matcher(openId).matches()) {
            throw new IllegalArgumentException("小程序会话参数无效");
        }
        String token = generateOpaqueToken();
        String payload = userId + "|" + userVersion + "|" + appId + "|" + openId;
        redis.opsForValue().set(MINI_KEY_PREFIX + token, payload, miniTtl);
        return new IssuedToken(token, "Bearer", miniTtl.toSeconds());
    }

    /**
     * 从独立小程序命名空间读取固定有效期的会话，保持原有效期。
     * 兼容历史两段格式；历史令牌不携带 openid，支付类接口要求重新登录。
     */
    public MiniTokenSession resolveMiniToken(String token) {
        if (token == null || !MINI_TOKEN.matcher(token).matches()) {
            return null;
        }
        String payload = redis.opsForValue().get(MINI_KEY_PREFIX + token);
        if (payload == null) {
            return null;
        }
        if (MINI_SESSION_V1.matcher(payload).matches()) {
            int separator = payload.indexOf('|');
            try {
                return new MiniTokenSession(
                        Long.parseLong(payload.substring(0, separator)),
                        Long.parseLong(payload.substring(separator + 1)));
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        if (!MINI_SESSION_V2.matcher(payload).matches()) {
            return null;
        }
        int first = payload.indexOf('|');
        int second = payload.indexOf('|', first + 1);
        int third = payload.indexOf('|', second + 1);
        try {
            return new MiniTokenSession(
                    Long.parseLong(payload.substring(0, first)),
                    Long.parseLong(payload.substring(first + 1, second)),
                    payload.substring(second + 1, third),
                    payload.substring(third + 1));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String generateOpaqueToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
