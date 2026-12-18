package com.rigour.mall.usecase.trade.checkout;

/** 私桶中手签原图和签后原件的相对键及内容摘要，不持久化临时访问链接。 */
public record ArchivedSignature(String signatureFileKey, String documentFileKey, String signatureSha256,
                                String documentSha256) {
    @Override
    public String toString() {
        return "ArchivedSignature[private]";
    }
}
