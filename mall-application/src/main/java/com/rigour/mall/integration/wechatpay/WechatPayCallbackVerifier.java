package com.rigour.mall.integration.wechatpay;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.time.Clock;
import java.time.Duration;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 微信支付回调验签与资源解密：校验平台公钥序列号、时间窗、原始请求体签名，
 * 解密后仅返回业务资源 JSON。失败只暴露通用错误码，不记录报文、密文与密钥。
 */
@Component
public class WechatPayCallbackVerifier {
    private static final Logger LOG = LoggerFactory.getLogger(WechatPayCallbackVerifier.class);
    private static final Duration TOLERANCE = Duration.ofSeconds(300);
    private static final int MAX_BODY_BYTES = 65536;
    private static final String ALGORITHM = "AEAD_AES_256_GCM";
    private static final String RESOURCE_TYPE = "encrypt-resource";
    private static final Pattern TIMESTAMP = Pattern.compile("[0-9]{1,12}");
    private static final Pattern HEADER_TOKEN = Pattern.compile("[!-~]{1,1024}");

    private final WechatPayProperties properties;
    private final ObjectMapper json;
    private final Clock clock;
    private volatile WechatPayCrypto crypto;

    @Autowired
    WechatPayCallbackVerifier(WechatPayProperties properties, ObjectMapper json) {
        this(properties, json, Clock.systemUTC());
    }

    WechatPayCallbackVerifier(WechatPayProperties properties, ObjectMapper json, Clock clock) {
        this.properties = properties;
        this.json = json;
        this.clock = clock;
    }

    /** 已验签并解密的回调资源；resource 为解密后的原始 JSON。 */
    public record Message(String eventType, String resourceType, String originalType, JsonNode resource) {}

    public Message verify(String timestamp, String nonce, String signature, String serial, byte[] body) {
        requireReady();
        if (invalidToken(timestamp, TIMESTAMP) || invalidToken(nonce, HEADER_TOKEN)
                || invalidToken(signature, HEADER_TOKEN) || invalidToken(serial, HEADER_TOKEN)) {
            throw unauthorized("回调签名头缺失或格式无效");
        }
        if (!properties.platformPublicKeySerial().equals(serial)) {
            LOG.error("微信支付回调平台公钥序列号不匹配");
            throw unauthorized("回调平台公钥序列号不匹配");
        }
        long seconds;
        try {
            seconds = Long.parseLong(timestamp);
        } catch (NumberFormatException invalid) {
            throw unauthorized("回调时间戳无效");
        }
        if (Math.abs(clock.instant().getEpochSecond() - seconds) > TOLERANCE.toSeconds()) {
            LOG.warn("微信支付回调时间戳超出允许范围");
            throw unauthorized("回调时间戳超出允许范围");
        }
        if (body == null || body.length == 0 || body.length > MAX_BODY_BYTES) {
            throw badRequest("回调报文为空或超过大小限制");
        }
        String message = timestamp + "\n" + nonce + "\n" + new String(body, UTF_8) + "\n";
        if (!crypto().verifyPlatform(message, signature)) {
            LOG.error("微信支付回调验签失败");
            throw unauthorized("回调签名校验失败");
        }
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (JacksonException invalid) {
            throw badRequest("回调报文不是有效 JSON");
        }
        if (root == null || !root.isObject()) {
            throw badRequest("回调报文结构无效");
        }
        String resourceType = text(root, "resource_type");
        String eventType = text(root, "event_type");
        if (!RESOURCE_TYPE.equals(resourceType)) {
            throw badRequest("回调资源类型无效");
        }
        JsonNode resource = root.get("resource");
        if (resource == null || !resource.isObject()) {
            throw badRequest("回调缺少加密资源");
        }
        String algorithm = text(resource, "algorithm");
        String ciphertext = text(resource, "ciphertext");
        String resourceNonce = text(resource, "nonce");
        String associatedData = text(resource, "associated_data");
        String originalType = text(resource, "original_type");
        if (!ALGORITHM.equals(algorithm) || ciphertext == null || ciphertext.isBlank()
                || resourceNonce == null || resourceNonce.isBlank()
                || originalType == null || originalType.isBlank()) {
            throw badRequest("回调加密资源字段无效");
        }
        String plaintext;
        try {
            plaintext = crypto().decryptResource(ciphertext, resourceNonce, associatedData);
        } catch (IllegalArgumentException invalid) {
            LOG.error("微信支付回调资源解密失败");
            throw badRequest("回调资源解密失败");
        }
        JsonNode decrypted;
        try {
            decrypted = json.readTree(plaintext);
        } catch (JacksonException invalid) {
            throw badRequest("回调资源不是有效 JSON");
        }
        if (decrypted == null || !decrypted.isObject()) {
            throw badRequest("回调资源结构无效");
        }
        return new Message(eventType, resourceType, originalType, decrypted);
    }

    private void requireReady() {
        if (!properties.enabled()) {
            throw WechatPayException.disabled();
        }
        if (!properties.ready()) {
            LOG.error("微信支付已启用但配置无效，无法校验回调");
            throw WechatPayException.unknown("CONFIG_INVALID", "微信支付配置无效");
        }
    }

    private WechatPayCrypto crypto() {
        WechatPayCrypto current = crypto;
        if (current == null) {
            synchronized (this) {
                current = crypto;
                if (current == null) {
                    try {
                        current = WechatPayCrypto.from(properties);
                    } catch (IllegalStateException invalid) {
                        LOG.error("微信支付密钥或证书配置无效");
                        throw WechatPayException.unknown("CONFIG_INVALID", "微信支付配置无效");
                    }
                    crypto = current;
                }
            }
        }
        return current;
    }

    private static boolean invalidToken(String value, Pattern pattern) {
        return value == null || !pattern.matcher(value).matches();
    }

    private static WechatPayException unauthorized(String reason) {
        LOG.warn("微信支付回调鉴权失败，原因={}", reason);
        return WechatPayException.rejected("CALLBACK_UNAUTHORIZED");
    }

    private static WechatPayException badRequest(String reason) {
        LOG.warn("微信支付回调报文无效，原因={}", reason);
        return WechatPayException.rejected("CALLBACK_BAD_REQUEST");
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.has(field) || !node.get(field).isString()) {
            return null;
        }
        return node.get(field).asString();
    }
}
