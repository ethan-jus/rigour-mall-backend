package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.TemplateProfile;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.media.UploadType;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

/** 在事务外将电子章写入当前环境私桶的 contract 日期目录，确认失败时仅补偿新文件。 */
@Service
public class ContractSealUploads {
    private static final Logger LOG = LoggerFactory.getLogger(ContractSealUploads.class);
    private final FileStorage storage;
    private final ContractTemplateSettings templates;
    private final ObjectMapper json;

    ContractSealUploads(FileStorage storage, ContractTemplateSettings templates, ObjectMapper json) {
        this.storage = storage;
        this.templates = templates;
        this.json = json;
    }

    public TemplateProfile confirm(String code, int version, String content, String sellerName, MultipartFile file, long actor) {
        var owner = new FileStorage.Owner("contract", templates.uploadOwner(code, version));
        validate(file);
        var upload = new FileStorage.Upload(FileStorage.Bucket.PRIVATE, owner, FileStorage.Uploader.STAFF,
                actor, "seal.png", "image/png", file.getSize());
        FileStorage.Metadata seal;
        try (var input = file.getInputStream()) {
            seal = storage.upload(upload, input);
        } catch (IOException error) {
            throw TradeError.SEAL_READ_FAILED.field("file");
        }
        try {
            var ref = json.writeValueAsString(Map.of("file_key", seal.objectKey(), "url", ""));
            return templates.confirm(code, version, content, sellerName, ref, false, actor);
        } catch (RuntimeException failure) {
            try {
                storage.delete(owner, seal.id());
            } catch (RuntimeException cleanup) {
                LOG.warn("未引用的合同电子章清理失败 模板={} 文件编号={}", code, seal.id());
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /** 已有上传校验覆盖 8 MiB、PNG 头尾及类型。继续核实像素数据以拦截损坏文件。 */
    static void validate(MultipartFile file) {
        UploadType type;
        try {
            type = UploadType.validate(file, false);
        } catch (BizException failure) {
            throw switch (failure.errorCode()) {
                case INVALID_IMAGE -> TradeError.SEAL_IMAGE_INVALID.field("file");
                case PAYLOAD_TOO_LARGE -> TradeError.SEAL_FILE_TOO_LARGE.field("file", failure.getMessage());
                case INVALID_PARAMETER -> TradeError.SEAL_FILE_INVALID.field("file", failure.getMessage());
                default -> failure;
            };
        }
        if (type != UploadType.PNG || file.getOriginalFilename() == null
                || !file.getOriginalFilename().toLowerCase(Locale.ROOT).endsWith(".png")) {
            throw TradeError.SEAL_PNG_REQUIRED.field("file");
        }
        var decoder = ImageIO.getImageReadersByFormatName("PNG").next();
        try (var raw = file.getInputStream(); var source = new MemoryCacheImageInputStream(raw)) {
            decoder.setInput(source, true, true);
            if ((long) decoder.getWidth(0) * decoder.getHeight(0) > 16_777_216L) {
                throw TradeError.SEAL_PIXEL_LIMIT.field("file");
            }
            decoder.read(0);
        } catch (IOException | IllegalArgumentException error) {
            throw TradeError.SEAL_PNG_CORRUPTED.field("file");
        } finally {
            decoder.dispose();
        }
    }
}
