package com.rigour.mall.usecase.trade;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.usecase.trade.view.OrderFileReference;
import org.springframework.stereotype.Component;

/** 在订单授权和合同归属校验完成后，为本次请求解析已签文件，不缓存私桶地址。 */
@Component
final class OrderContractFiles {
    private final CosObjectStorage storage;

    OrderContractFiles(CosObjectStorage storage) {
        this.storage = storage;
    }

    OrderFileReference signedContract(String status, String key) {
        if (!"SIGNED".equals(status) || key == null || key.isBlank()) {
            return null;
        }
        try {
            return new OrderFileReference(key, storage.signPrivateGet(key));
        } catch (BizException failure) {
            if (failure.errorCode() == ErrorCode.OBJECT_STORAGE_UNAVAILABLE
                    || failure.errorCode() == ErrorCode.INVALID_PARAMETER) {
                return new OrderFileReference(key, null);
            }
            throw failure;
        }
    }
}
