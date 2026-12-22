package com.rigour.mall.integration.wechatpay;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class WechatPayCallbackVerifierTest {
    private static final String SERIAL = "PUB_KEY_ID_TEST";
    private static final String NOTIFY = "https://mall.example.com/api/callback/v1/wechatpay/payments";
    private static final String REFUND_NOTIFY = "https://mall.example.com/api/callback/v1/wechatpay/refunds";
    private static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final Instant NOW = Instant.parse("2026-12-22T02:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static KeyPair merchant;
    private static KeyPair platform;
    private static String merchantPrivateKey;
    private static String platformPublicKey;
    private final ObjectMapper json = new ObjectMapper();

    @BeforeAll
    static void keys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        merchant = generator.generateKeyPair();
        platform = generator.generateKeyPair();
        merchantPrivateKey = pem("PRIVATE KEY", merchant.getPrivate().getEncoded());
        platformPublicKey = pem("PUBLIC KEY", platform.getPublic().getEncoded());
    }

    @Test
    void verifiesSignatureAndDecryptsResource() throws Exception {
        String plain = "{\"mchid\":\"1900000109\",\"appid\":\"wx-app\",\"out_trade_no\":\"ZF123\","
                + "\"trade_state\":\"SUCCESS\",\"transaction_id\":\"4200001\","
                + "\"success_time\":\"2026-12-22T10:05:00+08:00\","
                + "\"amount\":{\"total\":12345,\"currency\":\"CNY\"}}";
        byte[] body = callbackBody(plain);
        var headers = signedHeaders(body, NOW.getEpochSecond());

        var message = verifier(NOW).verify(headers[0], headers[1], headers[2], headers[3], body);

        assertThat(message.eventType()).isEqualTo("TRANSACTION.SUCCESS");
        assertThat(message.resourceType()).isEqualTo("encrypt-resource");
        assertThat(message.originalType()).isEqualTo("transaction");
        assertThat(message.resource().get("out_trade_no").asString()).isEqualTo("ZF123");
        assertThat(message.resource().get("amount").get("total").asLong()).isEqualTo(12345L);
    }

    @Test
    void rejectsMissingMalformedOrMismatchedAuthHeaders() throws Exception {
        byte[] body = callbackBody("{\"mchid\":\"1900000109\"}");
        var headers = signedHeaders(body, NOW.getEpochSecond());
        var verifier = verifier(NOW);

        assertRejected(verifier, null, headers[1], headers[2], headers[3], body, "CALLBACK_UNAUTHORIZED");
        assertRejected(verifier, headers[0], null, headers[2], headers[3], body, "CALLBACK_UNAUTHORIZED");
        assertRejected(verifier, "not-a-timestamp", headers[1], headers[2], headers[3], body,
                "CALLBACK_UNAUTHORIZED");
        assertRejected(verifier, headers[0], headers[1], headers[2], "PUB_KEY_ID_OTHER", body,
                "CALLBACK_UNAUTHORIZED");
        assertRejected(verifier, headers[0], headers[1], "bad-signature", headers[3], body,
                "CALLBACK_UNAUTHORIZED");
    }

    @Test
    void rejectsTimestampOutsideTolerance() throws Exception {
        byte[] body = callbackBody("{\"mchid\":\"1900000109\"}");
        var stale = signedHeaders(body, NOW.getEpochSecond() - 301);
        assertRejected(verifier(NOW), stale[0], stale[1], stale[2], stale[3], body, "CALLBACK_UNAUTHORIZED");
        var future = signedHeaders(body, NOW.getEpochSecond() + 301);
        assertRejected(verifier(NOW), future[0], future[1], future[2], future[3], body, "CALLBACK_UNAUTHORIZED");
    }

    @Test
    void rejectsTamperedBodyOrEmptyBody() throws Exception {
        byte[] body = callbackBody("{\"mchid\":\"1900000109\"}");
        var headers = signedHeaders(body, NOW.getEpochSecond());
        assertRejected(verifier(NOW), headers[0], headers[1], headers[2], headers[3],
                "{\"resource_type\":\"encrypt-resource\"}".getBytes(UTF_8), "CALLBACK_UNAUTHORIZED");
        assertRejected(verifier(NOW), headers[0], headers[1], headers[2], headers[3], new byte[0],
                "CALLBACK_BAD_REQUEST");
    }

    @Test
    void rejectsInvalidAlgorithmOrUndecryptableResource() throws Exception {
        String plain = "{\"mchid\":\"1900000109\"}";
        String cipher = encrypt(plain, "nonce-12byte", "transaction");
        String invalidAlgorithm = "{\"resource_type\":\"encrypt-resource\",\"event_type\":\"TRANSACTION.SUCCESS\","
                + "\"resource\":{\"algorithm\":\"AES\",\"ciphertext\":\"" + cipher + "\",\"nonce\":\"nonce-12byte\","
                + "\"associated_data\":\"transaction\",\"original_type\":\"transaction\"}}";
        byte[] badBody = invalidAlgorithm.getBytes(UTF_8);
        var badHeaders = signedHeaders(badBody, NOW.getEpochSecond());
        assertRejected(verifier(NOW), badHeaders[0], badHeaders[1], badHeaders[2], badHeaders[3], badBody,
                "CALLBACK_BAD_REQUEST");

        String badCipher = "{\"resource_type\":\"encrypt-resource\",\"event_type\":\"TRANSACTION.SUCCESS\","
                + "\"resource\":{\"algorithm\":\"AEAD_AES_256_GCM\",\"ciphertext\":\"AAAA\",\"nonce\":\"nonce-12byte\","
                + "\"associated_data\":\"transaction\",\"original_type\":\"transaction\"}}";
        byte[] badCipherBody = badCipher.getBytes(UTF_8);
        var badCipherHeaders = signedHeaders(badCipherBody, NOW.getEpochSecond());
        assertRejected(verifier(NOW), badCipherHeaders[0], badCipherHeaders[1], badCipherHeaders[2],
                badCipherHeaders[3], badCipherBody, "CALLBACK_BAD_REQUEST");
    }

    @Test
    void failsClosedWhenDisabled() throws Exception {
        var disabled = new WechatPayCallbackVerifier(new WechatPayProperties(false, "wx-app", "1900000109",
                API_V3_KEY, "MERCHANT_SERIAL_1", merchantPrivateKey, platformPublicKey, SERIAL, NOTIFY,
                REFUND_NOTIFY, "https://api.mch.weixin.qq.com", 2, 5), json, CLOCK);
        assertThatThrownBy(() -> disabled.verify("1", "n", "s", SERIAL, new byte[] {1}))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> assertThat(((WechatPayException) error).kind())
                        .isEqualTo(WechatPayException.Kind.DISABLED));
    }

    private WechatPayCallbackVerifier verifier(Instant now) {
        return new WechatPayCallbackVerifier(new WechatPayProperties(true, "wx-app", "1900000109",
                API_V3_KEY, "MERCHANT_SERIAL_1", merchantPrivateKey, platformPublicKey, SERIAL, NOTIFY,
                REFUND_NOTIFY, "https://api.mch.weixin.qq.com", 2, 5), json, Clock.fixed(now, ZoneOffset.UTC));
    }

    private void assertRejected(WechatPayCallbackVerifier verifier, String timestamp, String nonce,
                                String signature, String serial, byte[] body, String expectedCode) {
        assertThatThrownBy(() -> verifier.verify(timestamp, nonce, signature, serial, body))
                .isInstanceOf(WechatPayException.class)
                .satisfies(error -> {
                    var failure = (WechatPayException) error;
                    assertThat(failure.kind()).isEqualTo(WechatPayException.Kind.REJECTED);
                    assertThat(failure.upstreamCode()).isEqualTo(expectedCode);
                });
    }

    private byte[] callbackBody(String plaintext) throws Exception {
        String cipher = encrypt(plaintext, "nonce-12byte", "transaction");
        String body = "{\"id\":\"evt-1\",\"create_time\":\"2026-12-22T10:05:01+08:00\","
                + "\"resource_type\":\"encrypt-resource\",\"event_type\":\"TRANSACTION.SUCCESS\","
                + "\"summary\":\"支付成功\",\"resource\":{\"original_type\":\"transaction\","
                + "\"algorithm\":\"AEAD_AES_256_GCM\",\"ciphertext\":\"" + cipher + "\","
                + "\"associated_data\":\"transaction\",\"nonce\":\"nonce-12byte\"}}";
        return body.getBytes(UTF_8);
    }

    private String[] signedHeaders(byte[] body, long epochSeconds) throws Exception {
        String timestamp = Long.toString(epochSeconds);
        String nonce = "server-nonce";
        String message = timestamp + "\n" + nonce + "\n" + new String(body, UTF_8) + "\n";
        return new String[] {timestamp, nonce, sign(platform.getPrivate(), message), SERIAL};
    }

    private static String encrypt(String plaintext, String nonce, String aad) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(API_V3_KEY.getBytes(UTF_8), "AES"),
                new GCMParameterSpec(128, nonce.getBytes(UTF_8)));
        cipher.updateAAD(aad.getBytes(UTF_8));
        return Base64.getEncoder().encodeToString(cipher.doFinal(plaintext.getBytes(UTF_8)));
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n" + Base64.getMimeEncoder(64, "\n".getBytes(UTF_8)).encodeToString(der)
                + "\n-----END " + type + "-----";
    }

    private static String sign(PrivateKey key, String message) throws Exception {
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(key);
        signature.update(message.getBytes(UTF_8));
        return Base64.getEncoder().encodeToString(signature.sign());
    }
}
