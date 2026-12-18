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
        // 字段顺序固定；除合同号和 UTC 时刻外均为固定长度十六进制摘要，不拼接未转义用户输入。
        var message = String.join("\n", "mall-credit-v1", contractNo, time.toString(), QuoteTickets.hash(signer),
                preview.agreementDigest(), contentHash, files.signatureSha256(), files.documentSha256(), approvalHash, quoteHash);
        try {
            var proof = signAndVerify(keys, message);
            String fingerprint = QuoteTickets.hash(Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));
            return new SignedCheckoutAgreement(signer, preview.title(), preview.content(), contentHash,
                    files.signatureFileKey(), files.documentFileKey(), files.signatureSha256(), files.documentSha256(),
                    time, approvalHash, quoteHash, message, proof, fingerprint);
        } catch (GeneralSecurityException e) {
            throw unavailable();
        }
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
