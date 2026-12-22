package com.rigour.mall.integration.wechatpay;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class WechatPayCryptoTest {
    private static final byte[] API_V3_KEY = "0123456789abcdef0123456789abcdef".getBytes(UTF_8);
    private static KeyPair merchant;
    private static KeyPair platform;

    @BeforeAll
    static void keys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        merchant = generator.generateKeyPair();
        platform = generator.generateKeyPair();
    }

    @Test
    void signsWithMerchantKeyAndVerifiesWithPlatformKey() throws Exception {
        WechatPayCrypto crypto = new WechatPayCrypto(merchant.getPrivate(), platform.getPublic(), API_V3_KEY);
        String signature = crypto.signMerchant("GET\n/v3/certificates\n1700000000\nnonce\nbody\n");
        assertThat(verify(merchant.getPrivate(), "GET\n/v3/certificates\n1700000000\nnonce\nbody\n", signature)).isTrue();
        assertThat(crypto.verifyPlatform("GET\n/v3/certificates\n1700000000\nnonce\nbody\n", signature)).isFalse();
        assertThat(crypto.verifyPlatform("GET\n/v3/certificates\n1700000000\nnonce\nbody\n",
                sign(platform.getPrivate(), "GET\n/v3/certificates\n1700000000\nnonce\nbody\n"))).isTrue();
        assertThat(crypto.verifyPlatform("tampered", sign(platform.getPrivate(), "body"))).isFalse();
        assertThat(crypto.verifyPlatform("body", "不是Base64")).isFalse();
        assertThat(crypto.verifyPlatform("body", null)).isFalse();
    }

    @Test
    void parsesPemStrictlyAndKeepsCauseOnInvalidConfiguration() throws Exception {
        String privatePem = pem("PRIVATE KEY", merchant.getPrivate().getEncoded());
        String escaped = privatePem.replace("\n", "\\n");
        String signature = new WechatPayCrypto(WechatPayCrypto.parsePrivateKey(escaped),
                WechatPayCrypto.parsePublicKey(pem("PUBLIC KEY", platform.getPublic().getEncoded())), API_V3_KEY)
                .signMerchant("message");
        assertThat(verify(merchant.getPrivate(), "message", signature)).isTrue();
        assertThat(verify(platform.getPrivate(), "message", signature)).isFalse();
        assertThat(new WechatPayCrypto(merchant.getPrivate(), platform.getPublic(), API_V3_KEY).verifyPlatform("message",
                sign(merchant.getPrivate(), "message"))).isFalse();

        assertThatIllegalArgumentException().isThrownBy(() -> WechatPayCrypto.parsePrivateKey(
                pem("PUBLIC KEY", platform.getPublic().getEncoded())));
        assertThatIllegalArgumentException().isThrownBy(() -> WechatPayCrypto.parsePrivateKey(
                privatePem + "\n-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----"));
        assertThatIllegalArgumentException().isThrownBy(() -> WechatPayCrypto.parsePrivateKey("!!!!"));
        assertThatIllegalArgumentException().isThrownBy(() -> WechatPayCrypto.parsePrivateKey("  "));

        WechatPayProperties invalid = properties(true, "A".repeat(31), "https://api.mch.weixin.qq.com",
                "https://mall.example.com/api/callback/v1/wechatpay/payments",
                "https://mall.example.com/api/callback/v1/wechatpay/refunds", "PUB_KEY_ID_123");
        assertThatThrownBy(() -> WechatPayCrypto.from(invalid))
                .isInstanceOf(IllegalStateException.class)
                .hasCauseInstanceOf(Exception.class)
                .hasMessageNotContaining("0123456789");
    }

    @Test
    void decryptsCallbackResourceAndRejectsInvalidNonceOrTampering() throws Exception {
        WechatPayCrypto crypto = new WechatPayCrypto(merchant.getPrivate(), platform.getPublic(), API_V3_KEY);
        String nonce = "0123456789ab";
        String plain = "{\"out_trade_no\":\"ZF1\",\"trade_state\":\"SUCCESS\"}";
        String encrypted = encrypt(API_V3_KEY, nonce.getBytes(UTF_8), "transaction", plain);
        assertThat(crypto.decryptResource(encrypted, nonce, "transaction")).isEqualTo(plain);

        assertThatIllegalArgumentException().isThrownBy(() -> crypto.decryptResource(encrypted, "short", "transaction"));
        assertThatIllegalArgumentException().isThrownBy(() -> crypto.decryptResource(encrypted, nonce, "other"));
        String tampered = Base64.getEncoder().encodeToString(
                Arrays.copyOf(Base64.getDecoder().decode(encrypted), Base64.getDecoder().decode(encrypted).length - 1));
        assertThatIllegalArgumentException().isThrownBy(() -> crypto.decryptResource(tampered, nonce, "transaction"));
        assertThatIllegalArgumentException().isThrownBy(() -> crypto.decryptResource("", nonce, "transaction"));
    }

    @Test
    void propertiesRequireCompleteValidValuesAndMaskSecrets() {
        String notify = "https://mall.example.com/api/callback/v1/wechatpay/payments";
        String refundNotify = "https://mall.example.com/api/callback/v1/wechatpay/refunds";
        WechatPayProperties ready = properties(true, "k".repeat(32), "https://api.mch.weixin.qq.com/", notify,
                refundNotify, "PUB_KEY_ID_123");
        assertThat(ready.ready()).isTrue();
        assertThat(ready.normalizedBaseUrl()).isEqualTo("https://api.mch.weixin.qq.com");
        assertThat(ready.toString()).contains("mchId").doesNotContain("k".repeat(32)).doesNotContain("PRIVATE");

        assertThat(properties(false, "k".repeat(32), "https://api.mch.weixin.qq.com", notify, refundNotify,
                "PUB_KEY_ID_123").ready()).isFalse();
        assertThat(properties(true, "k".repeat(31), "https://api.mch.weixin.qq.com", notify, refundNotify,
                "PUB_KEY_ID_123").ready()).isFalse();
        assertThat(properties(true, "k".repeat(32), "https://api.mch.weixin.qq.com", "http://mall.example.com/notify",
                refundNotify, "PUB_KEY_ID_123").ready()).isFalse();
        assertThat(properties(true, "k".repeat(32), "http://127.0.0.1:9000", notify, refundNotify,
                "PUB_KEY_ID_123").ready()).isTrue();
        assertThat(properties(true, "k".repeat(32), "http://127.0.0.1.evil.com", notify, refundNotify,
                "PUB_KEY_ID_123").ready()).isFalse();
        assertThat(properties(true, "k".repeat(32), "https://user:pass@api.mch.weixin.qq.com", notify, refundNotify,
                "PUB_KEY_ID_123").ready()).isFalse();
        assertThat(properties(true, "k".repeat(32), "https://api.mch.weixin.qq.com?x=1", notify, refundNotify,
                "PUB_KEY_ID_123").ready()).isFalse();
        assertThat(properties(true, "k".repeat(32), "https://api.mch.weixin.qq.com", notify, refundNotify,
                "CERT_SERIAL_123").ready()).isFalse();

        WechatMiniProperties mini = new WechatMiniProperties("wx-app", "secret", "https://api.weixin.qq.com/", 5, 10);
        assertThat(mini.ready()).isTrue();
        assertThat(mini.normalizedBaseUrl()).isEqualTo("https://api.weixin.qq.com");
        assertThat(mini.toString()).doesNotContain("secret");
        assertThat(new WechatMiniProperties("wx-app", "secret", "http://[::1]:8080", 5, 10).ready()).isTrue();
        assertThat(new WechatMiniProperties("wx-app", "secret", "http://[::1].evil.com", 5, 10).ready()).isFalse();
    }

    @Test
    void startupValidationRejectsMismatchedAppIdAndIncompleteEnabledConfig() {
        String notify = "https://mall.example.com/api/callback/v1/wechatpay/payments";
        String refundNotify = "https://mall.example.com/api/callback/v1/wechatpay/refunds";
        WechatMiniProperties mini = new WechatMiniProperties("wx-app", "secret", "https://api.weixin.qq.com", 5, 10);
        WechatPayProperties disabled = properties(false, null, "https://api.mch.weixin.qq.com", null, null, null);
        WechatPayConfiguration.validate(null, disabled);
        WechatPayConfiguration.validate(null, null);

        WechatPayProperties enabled = properties(true, "k".repeat(32), "https://api.mch.weixin.qq.com", notify,
                refundNotify, "PUB_KEY_ID_123");
        WechatPayConfiguration.validate(mini, enabled);

        assertThatThrownBy(() -> WechatPayConfiguration.validate(null, enabled))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("小程序");
        assertThatThrownBy(() -> WechatPayConfiguration.validate(
                new WechatMiniProperties("wx-other", "secret", "https://api.weixin.qq.com", 5, 10), enabled))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("AppID");
        assertThatThrownBy(() -> WechatPayConfiguration.validate(mini,
                properties(true, "k".repeat(32), "https://api.mch.weixin.qq.com", notify, refundNotify, "BAD")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("k".repeat(32));
    }

    private static WechatPayProperties properties(
            boolean enabled, String apiV3Key, String baseUrl, String notifyUrl, String refundNotifyUrl, String serial) {
        return new WechatPayProperties(enabled, "wx-app", "1900000109", apiV3Key, "MERCHANT_SERIAL_1",
                "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----",
                "-----BEGIN PUBLIC KEY-----\nAAAA\n-----END PUBLIC KEY-----", serial, notifyUrl, refundNotifyUrl,
                baseUrl, 5, 10);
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

    private static boolean verify(PrivateKey key, String message, String signatureBase64) throws Exception {
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(key);
        signature.update(message.getBytes(UTF_8));
        byte[] signed = signature.sign();
        return Arrays.equals(signed, Base64.getDecoder().decode(signatureBase64));
    }

    private static String encrypt(byte[] key, byte[] nonce, String aad, String plain) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(aad.getBytes(UTF_8));
        return Base64.getEncoder().encodeToString(cipher.doFinal(plain.getBytes(UTF_8)));
    }
}
