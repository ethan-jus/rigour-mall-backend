package com.rigour.mall.integration.wechatpay;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayInputStream;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** 微信支付 APIv3 商户签名、平台验签与回调资源 AES-256-GCM 解密，不输出密钥与明文。 */
final class WechatPayCrypto {
    private static final String SIGNATURE_ALGORITHM = "SHA256withRSA";
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_NONCE_BYTES = 12;

    private final PrivateKey merchantKey;
    private final PublicKey platformKey;
    private final byte[] apiV3Key;

    WechatPayCrypto(PrivateKey merchantKey, PublicKey platformKey, byte[] apiV3Key) {
        if (merchantKey == null || platformKey == null) {
            throw new IllegalArgumentException("微信支付密钥不能为空");
        }
        if (apiV3Key == null || apiV3Key.length != 32) {
            throw new IllegalArgumentException("微信支付 APIv3 密钥须为 32 字节");
        }
        this.merchantKey = merchantKey;
        this.platformKey = platformKey;
        this.apiV3Key = apiV3Key.clone();
    }

    static WechatPayCrypto from(WechatPayProperties properties) {
        if (properties == null) {
            throw new IllegalStateException("微信支付配置缺失");
        }
        try {
            return new WechatPayCrypto(
                    parsePrivateKey(properties.privateKey()),
                    parsePublicKey(properties.platformPublicKey()),
                    properties.apiV3Key() == null ? null : properties.apiV3Key().getBytes(UTF_8));
        } catch (GeneralSecurityException | RuntimeException error) {
            throw new IllegalStateException("微信支付密钥或证书配置无效", error);
        }
    }

    static PrivateKey parsePrivateKey(String pemOrBase64) throws GeneralSecurityException {
        byte[] der = decodePem(pemOrBase64, "PRIVATE KEY");
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    static PublicKey parsePublicKey(String pemOrBase64) throws GeneralSecurityException {
        if (pemOrBase64 != null && pemOrBase64.contains("BEGIN CERTIFICATE")) {
            byte[] der = decodePem(pemOrBase64, "CERTIFICATE");
            X509Certificate certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(der));
            return certificate.getPublicKey();
        }
        byte[] der = decodePem(pemOrBase64, "PUBLIC KEY");
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    }

    private static byte[] decodePem(String value, String type) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("密钥内容为空");
        }
        String normalized = value.replace("\\n", "\n").trim();
        String begin = "-----BEGIN " + type + "-----";
        String end = "-----END " + type + "-----";
        String body = normalized;
        if (normalized.contains("-----")) {
            if (!normalized.startsWith(begin) || !normalized.endsWith(end)) {
                throw new IllegalArgumentException("密钥 PEM 标识不匹配");
            }
            body = normalized.substring(begin.length(), normalized.length() - end.length());
            if (body.contains("-----")) {
                throw new IllegalArgumentException("密钥 PEM 包含多余块");
            }
        }
        String compact = body.replaceAll("\\s", "");
        if (compact.isEmpty()) {
            throw new IllegalArgumentException("密钥内容为空");
        }
        try {
            return Base64.getDecoder().decode(compact);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("密钥编码无效");
        }
    }

    String signMerchant(String message) {
        try {
            Signature signature = Signature.getInstance(SIGNATURE_ALGORITHM);
            signature.initSign(merchantKey);
            signature.update(message.getBytes(UTF_8));
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("微信支付请求签名失败", error);
        }
    }

    boolean verifyPlatform(String message, String signatureBase64) {
        if (message == null || signatureBase64 == null || signatureBase64.isBlank()) {
            return false;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(signatureBase64.trim());
            Signature signature = Signature.getInstance(SIGNATURE_ALGORITHM);
            signature.initVerify(platformKey);
            signature.update(message.getBytes(UTF_8));
            return signature.verify(decoded);
        } catch (GeneralSecurityException | IllegalArgumentException error) {
            return false;
        }
    }

    String decryptResource(String ciphertext, String nonce, String associatedData) {
        if (ciphertext == null || ciphertext.isBlank() || nonce == null || nonce.isBlank()) {
            throw new IllegalArgumentException("回调资源缺少密文或随机串");
        }
        byte[] nonceBytes = nonce.getBytes(UTF_8);
        if (nonceBytes.length != GCM_NONCE_BYTES) {
            throw new IllegalArgumentException("回调资源随机串长度无效");
        }
        try {
            byte[] encrypted = Base64.getDecoder().decode(ciphertext);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    new SecretKeySpec(apiV3Key, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, nonceBytes));
            if (associatedData != null && !associatedData.isEmpty()) {
                cipher.updateAAD(associatedData.getBytes(UTF_8));
            }
            return new String(cipher.doFinal(encrypted), UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException error) {
            throw new IllegalArgumentException("回调资源解密失败", error);
        }
    }
}
