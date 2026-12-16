package com.rigour.mall.integration.cos;

import com.rigour.mall.foundation.FileStorage.Bucket;
import java.io.InputStream;
import java.io.OutputStream;
import org.springframework.stereotype.Component;

/** 财务附件只使用当前环境私桶。仅接受服务端目录和数据库已授权的文件键。 */
@Component
public class FinanceObjectStorage {
    private final CosRestObjectStorage cos;

    FinanceObjectStorage(CosRestObjectStorage cos) {
        this.cos = cos;
    }

    public String upload(String module, String extension, String mime, long size, InputStream stream) {
        String key = cos.financeKey(module, extension);
        cos.putFile(Bucket.PRIVATE, key, mime, size, stream);
        return key;
    }

    public String sign(String key) {
        return cos.signPrivateGet(key);
    }

    public void download(String key, OutputStream output) {
        cos.signPrivateGet(key);
        cos.getFile(Bucket.PRIVATE, key, output);
    }

    public void discard(String key) {
        cos.deleteFile(Bucket.PRIVATE, key);
    }
}
