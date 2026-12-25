package com.rigour.mall.usecase.trade;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.usecase.trade.view.OrderFileReference;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** 在订单授权和合同归属校验完成后，为本次请求解析已签文件，不缓存私桶地址。 */
@Component
public final class OrderContractFiles {
    private final CosObjectStorage storage;

    OrderContractFiles(CosObjectStorage storage) {
        this.storage = storage;
    }

    /** 只允许合同章专属目录。手签、PDF 和其他业务附件不能作为章返回。 */
    public String sealUrl(String key) {
        if (key == null || !key.matches("(?:[a-zA-Z0-9_-]+/)*contract/(?:[0-9]{4}/[0-9]{2}/[0-9]{2}/)?[a-zA-Z0-9_-]+[.]png")) {
            return null;
        }
        return signedUrl(key);
    }

    /** 仅限签约前的原报价，不能延长已签合同或其他文件的访问时限。 */
    public String quoteSealUrl(String key, Instant expiresAt) {
        return signedUrl(key, java.util.Objects.requireNonNull(expiresAt));
    }

    String signedUrl(String key) {
        return signedUrl(key, null);
    }

    private String signedUrl(String key, Instant quoteExpiry) {
        if (key == null || key.isBlank()) return null;
        try {
            return quoteExpiry == null ? storage.signPrivateGet(key) : storage.signQuoteSeal(key, quoteExpiry);
        } catch (BizException failure) {
            if (failure.errorCode() == ErrorCode.OBJECT_STORAGE_UNAVAILABLE
                    || failure.errorCode() == ErrorCode.INVALID_PARAMETER) return null;
            throw failure;
        }
    }

    OrderFileReference signedContract(String status, String key) {
        if (!"SIGNED".equals(status) || key == null || key.isBlank()) {
            return null;
        }
        return new OrderFileReference(key, signedUrl(key));
    }
}
