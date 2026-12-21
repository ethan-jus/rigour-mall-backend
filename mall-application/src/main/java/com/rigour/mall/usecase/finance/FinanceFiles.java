package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.integration.cos.FinanceObjectStorage;
import com.rigour.mall.usecase.media.UploadType;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Map;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

/** 数据库存文件键和空 URL，返回原件时重新按私桶签发。 */
@Service
public class FinanceFiles {
    private final FinanceObjectStorage storage;
    private final ObjectMapper json;

    FinanceFiles(FinanceObjectStorage storage, ObjectMapper json) {
        this.storage = storage;
        this.json = json;
    }

    public String upload(String module, MultipartFile file) {
        var type = "invoice".equals(module) ? UploadType.invoice(file) : UploadType.validate(file, false);
        try (var input = file.getInputStream()) {
            String key = storage.upload(module, type.extension(), type.contentType(), file.getSize(), input);
            return json.writeValueAsString(Map.of("file_key", key, "url", ""));
        } catch (IOException e) {
            throw FinanceError.ATTACHMENT_UNREADABLE.exception();
        }
    }

    private String key(String ref) {
        String key = json.readTree(ref).path("file_key").asString("");
        if (key.isBlank()) throw FinanceError.ATTACHMENT_NOT_FOUND.exception();
        return key;
    }

    public String url(String ref) {
        return storage.sign(key(ref));
    }

    public void download(String ref, OutputStream output) {
        storage.download(key(ref), output);
    }

    /** 只清理由本次提交生成且未引用的临时文件。 */
    public void discard(String ref) {
        try {
            storage.discard(key(ref));
        } catch (RuntimeException error) {
            LoggerFactory.getLogger(FinanceFiles.class).warn("财务上传未引用的附件清理失败，需核对存储日志");
        }
    }
}
