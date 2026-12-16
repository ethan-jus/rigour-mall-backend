package com.rigour.mall.integration.cos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

import com.rigour.mall.AdminHttpTestSupport;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import java.io.InputStream;
import java.io.OutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@TestPropertySource(properties = {
        "mall.cos.mini-display-domains=banner", "mall.cos.public-file-prefix=test/material",
        "mall.cos.public-bucket.enabled=true", "mall.cos.public-bucket.bucket=test-123456",
        "mall.cos.public-bucket.region=qa-test", "mall.cos.public-bucket.key-prefix=test/catalog",
        "mall.cos.public-bucket.delivery-base-url=https://images.example.invalid",
        "mall.cos.public-bucket.secret-id=fixture", "mall.cos.public-bucket.secret-key=fixture"
})
public abstract class BannerStorageSupport extends AdminHttpTestSupport {
    @MockitoSpyBean CosRestObjectStorage cos;
    protected volatile boolean failUpload;
    protected volatile boolean failDelete;

    @BeforeEach
    void isolateNetworkOnly() {
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            if (failUpload) {
                throw new BizException(ErrorCode.OBJECT_STORAGE_UPSTREAM_FAILURE, "模拟上传中断");
            }
            call.getArgument(4, InputStream.class).transferTo(OutputStream.nullOutputStream());
            return null;
        }).when(cos).putFile(any(), anyString(), anyString(), anyLong(), any());
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            if (failDelete) {
                throw new BizException(ErrorCode.OBJECT_STORAGE_UPSTREAM_FAILURE, "模拟删除中断");
            }
            return null;
        }).when(cos).deleteFile(any(), anyString());
    }
}
