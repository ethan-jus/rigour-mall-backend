package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.contract.api.SignedCheckoutAgreement;
import com.rigour.mall.foundation.BizException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 平台对本次授权、合同和归档摘要出具可独立复核的回执，不代替手签或个人身份认证。 */
@Component
final class ContractReceipts {
    private static final String ALGORITHM = "Ed25519";
    private final KeyPair keys;

    ContractReceipts(@Value("${mall.contract.receipt-private-key:}") String secret,
                     @Value("${mall.contract.receipt-public-key:}") String trusted) {
        keys = load(secret, trusted);
    }

    private static KeyPair load(String secret, String trusted) {
        if (secret.isBlank() || trusted.isBlank()) return null;
        try {
            var factory = KeyFactory.getInstance(ALGORITHM);
            var pair = new KeyPair(factory.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(trusted))),
                    factory.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(secret))));
            signAndVerify(pair, "mall-receipt-key-check");
            return pair;
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            // 签约配置错误不能影响其他支付方式，也不能使用临时生成的密钥。
            return null;
        }
    }

    boolean ready() {
        return keys != null;
    }

    SignedCheckoutAgreement attest(String contractNo, String signer, CreditContractPreview preview,
            ArchivedSignature files, Instant time, String approvalHash, String quoteHash) {
        if (!ready()) throw unavailable();
        String contentHash = QuoteTickets.hash(preview.content());
        var message = message(contractNo, time, signer, preview.agreementDigest(), contentHash,
                files.signatureSha256(), files.documentSha256(), approvalHash, quoteHash);
        try {
            var proof = signAndVerify(keys, message);
            return new SignedCheckoutAgreement(signer, preview.title(), preview.content(), contentHash,
                    files.signatureFileKey(), files.documentFileKey(), files.signatureSha256(), files.documentSha256(),
                    time, approvalHash, quoteHash, message, proof, fingerprint());
        } catch (GeneralSecurityException e) {
            throw unavailable();
        }
    }

    /** 建单前核对持锁合同保存的回执。仅凭 HT 编号、文件名或已签状态不能放行。 */
    boolean matches(String contractNo, SignedCheckoutAgreement signed) {
        if (!ready() || signed == null) {
            return false;
        }
        var fields = signed.receiptMessage().split("\n", -1);
        if (fields.length != 10 || !fields[4].matches("[0-9a-f]{64}")
                || !signed.keyFingerprint().equals(fingerprint())) {
            return false;
        }
        String expected = message(contractNo, signed.signedAt(), signed.signerUserNo(), fields[4],
                signed.contentSha256(), signed.signatureSha256(), signed.documentSha256(),
                signed.approvalHash(), signed.quoteHash());
        if (!expected.equals(signed.receiptMessage())) {
            return false;
        }
        try {
            var verifier = Signature.getInstance(ALGORITHM);
            verifier.initVerify(keys.getPublic());
            verifier.update(expected.getBytes(StandardCharsets.UTF_8));
            return verifier.verify(Base64.getDecoder().decode(signed.receiptSignature()));
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            return false;
        }
    }

    private String fingerprint() {
        return QuoteTickets.hash(Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));
    }

    // 回执格式固定，签发和建单复核使用同一顺序。除合同号和 UTC 时刻外均为固定长度的摘要。
    private static String message(String contractNo, Instant time, String signer, String agreementDigest,
                                  String contentHash, String signatureHash, String documentHash,
                                  String approvalHash, String quoteHash) {
        return String.join("\n", "mall-credit-v1", contractNo, time.toString(), QuoteTickets.hash(signer),
                agreementDigest, contentHash, signatureHash, documentHash, approvalHash, quoteHash);
    }

    private static String signAndVerify(KeyPair keys, String message) throws GeneralSecurityException {
        var bytes = message.getBytes(StandardCharsets.UTF_8);
        var signature = Signature.getInstance(ALGORITHM);
        signature.initSign(keys.getPrivate());
        signature.update(bytes);
        var proof = signature.sign();
        signature.initVerify(keys.getPublic());
        signature.update(bytes);
        if (!signature.verify(proof)) throw new GeneralSecurityException("签约回执校验未通过");
        return Base64.getEncoder().encodeToString(proof);
    }

    private static BizException unavailable() {
        return BizException.stateConflict("签约回执暂不可用，请稍后重试或更换支付方式");
    }
}
