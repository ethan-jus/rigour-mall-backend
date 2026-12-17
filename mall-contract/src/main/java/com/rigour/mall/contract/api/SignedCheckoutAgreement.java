package com.rigour.mall.contract.api;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * 下单人对服务端生成的本次合同原文手签后，由可信归档服务提供的签署依据。
 *
 * @param signerUserNo 实际下单人会员编号。
 * @param title 签署时看到的合同标题。
 * @param content 签署时已展开变量的纯文本正文。
 * @param contentSha256 正文原始 UTF-8 字节的 SHA-256。
 * @param signatureFileKey 私桶手签图片对象键。
 * @param documentFileKey 私桶签后 PDF 对象键。
 * @param signatureSha256 归档手签 PNG 文件的 SHA-256。
 * @param documentSha256 归档合同 PDF 文件的 SHA-256。
 * @param signedAt 服务端记录的实际手签时间。
 * @param approvalHash 本单负责人验证凭证的 SHA-256。
 * @param receiptMessage UTF-8 平台签约回执原文，按行分隔。
 * @param receiptSignature 服务端回执签名（Base64）。
 * @param keyFingerprint 已配置的回执公钥指纹，供查找当时的受信公钥。
 * @param quoteHash 本次预结算报价凭证的 SHA-256。
 */
public record SignedCheckoutAgreement(
        String signerUserNo, String title, String content, String contentSha256,
        String signatureFileKey, String documentFileKey, String signatureSha256, String documentSha256,
        Instant signedAt, String approvalHash, String quoteHash,
        String receiptMessage, String receiptSignature, String keyFingerprint) {
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");

    public SignedCheckoutAgreement {
        if (signerUserNo == null || signerUserNo.isBlank() || signedAt == null || title == null || title.isBlank()
                || content == null || content.isBlank() || !digest(content).equals(contentSha256)
                || !validKey(signatureFileKey, ".png") || !validKey(documentFileKey, ".pdf")
                || receiptMessage == null || receiptMessage.isBlank() || receiptSignature == null
                || receiptSignature.isBlank() || !hash(keyFingerprint)
                || !hash(signatureSha256) || !hash(documentSha256) || !hash(approvalHash) || !hash(quoteHash)) {
            throw new IllegalArgumentException("合同签署依据不完整或正文与签署摘要不一致");
        }
    }

    private static boolean hash(String value) {
        return value != null && DIGEST.matcher(value).matches();
    }

    private static boolean validKey(String key, String suffix) {
        return key != null && key.endsWith(suffix) && key.matches("[a-zA-Z0-9_-][a-zA-Z0-9._/-]*")
                && !key.contains("..") && !key.contains("//");
    }

    private static String digest(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public String toString() {
        return "SignedCheckoutAgreement[已隐藏签署资料]";
    }
}
