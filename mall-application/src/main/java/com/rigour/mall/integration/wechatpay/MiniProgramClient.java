package com.rigour.mall.integration.wechatpay;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 微信小程序服务端接口：登录换取 openid、稳定版 access_token（Redis 共享缓存）与手机号快速验证。
 * 不记录 appSecret、access_token 与手机号原文。
 */
@Component
public class MiniProgramClient {
    private static final Logger LOG = LoggerFactory.getLogger(MiniProgramClient.class);
    private static final String OPEN_ID = "[A-Za-z0-9_-]{1,128}";
    private static final String ACCESS_TOKEN = "[A-Za-z0-9_-]{1,512}";
    private static final String MAINLAND_PHONE = "1[3-9][0-9]{9}";
    private static final String COUNTRY_CODE = "[0-9]{1,4}";
    private static final String TOKEN_KEY_PREFIX = "rigour:mall:wechat:mini:access-token:";
    private static final Set<Integer> CODE_INVALID_CODES = Set.of(40029, 40163, 41008);
    private static final Set<Integer> TOKEN_EXPIRED_CODES = Set.of(40001, 40014, 42001);
    private static final int TOKEN_TTL_SAFETY_SECONDS = 300;

    private final WechatMiniProperties props;
    private final ObjectMapper json;
    private final HttpClient client;
    private final TokenCache cache;

    @Autowired
    MiniProgramClient(WechatMiniProperties props, ObjectMapper json, StringRedisTemplate redis) {
        this(props, json, new RedisTokenCache(redis));
    }

    MiniProgramClient(WechatMiniProperties props, ObjectMapper json) {
        this(props, json, new MemoryTokenCache());
    }

    MiniProgramClient(WechatMiniProperties props, ObjectMapper json, TokenCache cache) {
        this.props = props;
        this.json = json;
        this.cache = cache;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(1, props.connectTimeoutSeconds())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** 经 jscode2session 核验得到的小程序身份；session_key 不落库也不记录。 */
    public record LoginIdentity(String openId, String unionId) {}

    /** 经手机号快速验证接口换取的号码信息；仅使用大陆手机号。 */
    public record PhoneIdentity(String purePhoneNumber, String countryCode) {}

    public LoginIdentity jscode2session(String code) {
        if (!props.ready()) {
            throw WechatMiniException.disabled();
        }
        String url = props.normalizedBaseUrl() + "/sns/jscode2session?appid=" + encode(props.appId())
                + "&secret=" + encode(props.appSecret()) + "&js_code=" + encode(code)
                + "&grant_type=authorization_code";
        JsonNode body = get(url);
        int errcode = intValue(body, "errcode");
        if (errcode != 0) {
            String upstream = Integer.toString(errcode);
            LOG.warn("微信小程序登录接口返回错误，errcode={}", upstream);
            if (CODE_INVALID_CODES.contains(errcode)) {
                throw WechatMiniException.invalidCode(upstream);
            }
            throw WechatMiniException.unavailable(upstream, null);
        }
        String openId = text(body, "openid");
        if (openId == null || !openId.matches(OPEN_ID)) {
            LOG.warn("微信小程序登录接口响应缺少有效 openid");
            throw WechatMiniException.unavailable("INVALID_RESPONSE", null);
        }
        String unionId = text(body, "unionid");
        if (unionId != null && !unionId.matches(OPEN_ID)) {
            unionId = null;
        }
        return new LoginIdentity(openId, unionId);
    }

    /**
     * 用一次性手机号 code 换取大陆手机号。
     * access_token 失效时强制刷新并重试一次；非大陆号码或缺少号码视为号码无效。
     */
    public PhoneIdentity getPhoneNumber(String code) {
        if (!props.ready()) {
            throw WechatMiniException.disabled();
        }
        String token = accessToken(false);
        JsonNode body = postPhoneCode(token, code);
        int errcode = intValue(body, "errcode");
        if (TOKEN_EXPIRED_CODES.contains(errcode)) {
            LOG.warn("微信小程序 access_token 失效，errcode={}，强制刷新后重试", errcode);
            cache.evict(props.appId());
            token = accessToken(true);
            body = postPhoneCode(token, code);
            errcode = intValue(body, "errcode");
        }
        if (errcode != 0) {
            String upstream = Integer.toString(errcode);
            LOG.warn("微信小程序手机号接口返回错误，errcode={}", upstream);
            if (CODE_INVALID_CODES.contains(errcode)) {
                throw WechatMiniException.invalidCode(upstream);
            }
            throw WechatMiniException.unavailable(upstream, null);
        }
        JsonNode info = body.path("phone_info");
        String purePhoneNumber = text(info, "purePhoneNumber");
        if (purePhoneNumber == null || !purePhoneNumber.matches(MAINLAND_PHONE)) {
            LOG.warn("微信小程序手机号接口响应缺少有效大陆手机号");
            throw WechatMiniException.invalidPhone();
        }
        String countryCode = text(info, "countryCode");
        return new PhoneIdentity(purePhoneNumber,
                countryCode != null && countryCode.matches(COUNTRY_CODE) ? countryCode : null);
    }

    private JsonNode postPhoneCode(String accessToken, String code) {
        var payload = json.createObjectNode().put("code", code);
        return postJson(props.normalizedBaseUrl() + "/wxa/business/getuserphonenumber?access_token="
                + encode(accessToken), payload);
    }

    private String accessToken(boolean forceRefresh) {
        if (!forceRefresh) {
            String cached = cache.get(props.appId());
            if (cached != null && cached.matches(ACCESS_TOKEN)) {
                return cached;
            }
        }
        var payload = json.createObjectNode()
                .put("grant_type", "client_credential")
                .put("appid", props.appId())
                .put("secret", props.appSecret())
                .put("force_refresh", forceRefresh);
        JsonNode body = postJson(props.normalizedBaseUrl() + "/cgi-bin/stable_token", payload);
        int errcode = intValue(body, "errcode");
        if (errcode != 0) {
            String upstream = Integer.toString(errcode);
            LOG.warn("微信小程序 access_token 接口返回错误，errcode={}", upstream);
            throw WechatMiniException.unavailable(upstream, null);
        }
        String token = text(body, "access_token");
        int expiresIn = intValue(body, "expires_in");
        if (token == null || !token.matches(ACCESS_TOKEN) || expiresIn <= 0) {
            LOG.warn("微信小程序 access_token 接口响应无效");
            throw WechatMiniException.unavailable("INVALID_RESPONSE", null);
        }
        cache.put(props.appId(), token, expiresIn);
        return token;
    }

    private JsonNode get(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.max(1, props.requestTimeoutSeconds())))
                    .GET()
                    .build();
            return send(request);
        } catch (IllegalArgumentException error) {
            throw WechatMiniException.unavailable("NETWORK_ERROR", error);
        }
    }

    private JsonNode postJson(String url, JsonNode payload) {
        try {
            byte[] bytes = json.writeValueAsBytes(payload);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.max(1, props.requestTimeoutSeconds())))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(bytes))
                    .build();
            return send(request);
        } catch (IllegalArgumentException | JacksonException error) {
            throw WechatMiniException.unavailable("NETWORK_ERROR", error);
        }
    }

    private JsonNode send(HttpRequest request) {
        try {
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw WechatMiniException.unavailable("HTTP_" + response.statusCode(), null);
            }
            return json.readTree(response.body());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw WechatMiniException.unavailable("INTERRUPTED", interrupted);
        } catch (IOException | JacksonException error) {
            throw WechatMiniException.unavailable("NETWORK_ERROR", error);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, UTF_8);
    }

    private static int intValue(JsonNode node, String field) {
        if (node == null || !node.has(field) || !node.get(field).isNumber()) {
            return 0;
        }
        return node.get(field).asInt();
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.has(field) || !node.get(field).isString()) {
            return null;
        }
        String value = node.get(field).asText();
        return value == null || value.isBlank() ? null : value;
    }

    /** 小程序 access_token 缓存：生产按 appId 写入 Redis 多实例共享，测试使用内存实现。 */
    interface TokenCache {
        String get(String appId);

        void put(String appId, String token, int expiresInSeconds);

        void evict(String appId);
    }

    static final class RedisTokenCache implements TokenCache {
        private final StringRedisTemplate redis;

        RedisTokenCache(StringRedisTemplate redis) {
            this.redis = redis;
        }

        @Override
        public String get(String appId) {
            return redis.opsForValue().get(TOKEN_KEY_PREFIX + appId);
        }

        @Override
        public void put(String appId, String token, int expiresInSeconds) {
            int ttl = expiresInSeconds > TOKEN_TTL_SAFETY_SECONDS * 2
                    ? expiresInSeconds - TOKEN_TTL_SAFETY_SECONDS
                    : Math.max(60, expiresInSeconds / 2);
            redis.opsForValue().set(TOKEN_KEY_PREFIX + appId, token, Duration.ofSeconds(ttl));
        }

        @Override
        public void evict(String appId) {
            redis.delete(TOKEN_KEY_PREFIX + appId);
        }
    }

    static final class MemoryTokenCache implements TokenCache {
        private final Map<String, String> tokens = new ConcurrentHashMap<>();

        @Override
        public String get(String appId) {
            return tokens.get(appId);
        }

        @Override
        public void put(String appId, String token, int expiresInSeconds) {
            tokens.put(appId, token);
        }

        @Override
        public void evict(String appId) {
            tokens.remove(appId);
        }
    }
}
